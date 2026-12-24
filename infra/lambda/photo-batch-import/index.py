import base64
import hashlib
import json
import os
import posixpath
import stat
import tempfile
import threading
import warnings
import urllib.parse
import urllib.request
import uuid
import zipfile
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import datetime, timezone

import boto3
from PIL import Image, ImageOps, UnidentifiedImageError

Image.MAX_IMAGE_PIXELS = 120_000_000
warnings.simplefilter("error", Image.DecompressionBombWarning)

MAX_COMPRESSED_BYTES = 500_000_000
MAX_IMAGES = 1_000
MAX_UNCOMPRESSED_BYTES = 2_000_000_000
MAX_IMAGE_BYTES = 25_000_000
MAX_ZIP_ENTRIES = 5_000
MAX_COMPRESSION_RATIO = 100
MAX_WORKERS = min(max(int(os.environ.get("MAX_ENTRY_WORKERS", "4")), 1), 16)
JPEG_SIGNATURE = b"\xff\xd8\xff"
PNG_SIGNATURE = b"\x89PNG\r\n\x1a\n"
ALLOWED_EXTENSIONS = {".jpg", ".jpeg", ".png"}

s3 = boto3.client("s3")
dynamodb = boto3.resource("dynamodb")
secrets = boto3.client("secretsmanager")
cloudwatch = boto3.client("cloudwatch")
_AUTH_HEADER = None


class InvalidArchive(Exception):
    pass


def utc_now():
    return datetime.now(timezone.utc).isoformat()


def _value(image, key):
    return image.get(key, {}).get("S")


def _internal_auth_header():
    global _AUTH_HEADER
    if _AUTH_HEADER:
        return _AUTH_HEADER
    secret = secrets.get_secret_value(SecretId=os.environ["INTERNAL_SECRET_ARN"])
    value = json.loads(secret["SecretString"])
    raw = f"{value['username']}:{value['password']}".encode()
    _AUTH_HEADER = "Basic " + base64.b64encode(raw).decode()
    return _AUTH_HEADER


def _mark_batch(batch_id, status, **values):
    table = dynamodb.Table(os.environ["BATCH_TABLE"])
    names = {"#status": "status"}
    expression_values = {":status": status, ":now": utc_now()}
    sets = ["#status = :status", "updatedAt = :now"]
    for name, value in values.items():
        key = f"#{name}"
        token = f":{name}"
        names[key] = name
        expression_values[token] = value
        sets.append(f"{key} = {token}")
    table.update_item(
        Key={"batchId": batch_id},
        UpdateExpression="SET " + ", ".join(sets),
        ExpressionAttributeNames=names,
        ExpressionAttributeValues=expression_values,
    )


def _record_entry(batch_id, entry_key, photo_id, original_filename, status, reason=None):
    """Atomically writes the entry result and its matching batch counter."""
    entries = dynamodb.Table(os.environ["BATCH_ENTRIES_TABLE"])
    batch_table = dynamodb.Table(os.environ["BATCH_TABLE"])
    counter = {
        "COMPLETED": "acceptedCount",
        "SKIPPED": "skippedCount",
        "FAILED": "failedCount",
    }[status]
    now = utc_now()
    item = {
        "batchId": batch_id,
        "entryKey": entry_key,
        "photoId": photo_id,
        "originalFilename": os.path.basename(original_filename) if original_filename else "",
        "status": status,
        "updatedAt": now,
    }
    if reason:
        item["reason"] = reason[:300]
    try:
        dynamodb.meta.client.transact_write_items(
            TransactItems=[
                {
                    "Put": {
                        "TableName": entries.name,
                        "Item": {key: _to_attribute(value) for key, value in item.items()},
                        "ConditionExpression": "attribute_not_exists(batchId)",
                    }
                },
                {
                    "Update": {
                        "TableName": batch_table.name,
                        "Key": {"batchId": {"S": batch_id}},
                        "UpdateExpression": "SET updatedAt = :now ADD #counter :one",
                        "ConditionExpression": "attribute_exists(batchId)",
                        "ExpressionAttributeNames": {"#counter": counter},
                        "ExpressionAttributeValues": {
                            ":now": {"S": now},
                            ":one": {"N": "1"},
                        },
                    }
                },
            ]
        )
        return True
    except dynamodb.meta.client.exceptions.TransactionCanceledException:
        existing = entries.get_item(
            Key={"batchId": batch_id, "entryKey": entry_key},
            ConsistentRead=True,
        ).get("Item")
        if existing:
            return False
        raise


def _to_attribute(value):
    if isinstance(value, bool):
        return {"BOOL": value}
    if isinstance(value, (int, float)):
        return {"N": str(value)}
    return {"S": str(value)}


def _safe_member_name(name):
    if not name or "\x00" in name:
        raise InvalidArchive("empty_or_invalid_path")
    normalized = name.replace("\\", "/")
    if normalized.startswith("/") or (len(normalized) > 1 and normalized[1] == ":"):
        raise InvalidArchive("absolute_path")
    pieces = normalized.split("/")
    if any(piece in ("", ".", "..") for piece in pieces[:-1]) or ".." in pieces:
        raise InvalidArchive("path_traversal")
    clean = posixpath.normpath(normalized)
    if clean in ("", ".") or clean.startswith("../"):
        raise InvalidArchive("path_traversal")
    return clean


def _validate_archive(zip_file):
    infos = zip_file.infolist()
    if len(infos) > MAX_ZIP_ENTRIES:
        raise InvalidArchive("too_many_archive_entries")
    total_uncompressed = 0
    normalized = []
    seen_names = set()
    image_count = 0
    for index, info in enumerate(infos):
        name = _safe_member_name(info.filename)
        mode = info.external_attr >> 16
        if stat.S_ISLNK(mode):
            raise InvalidArchive("symlink_entry")
        if info.is_dir():
            continue
        if info.flag_bits & 0x1:
            normalized.append((index, name, info, None, "encrypted_entry"))
            continue
        total_uncompressed += info.file_size
        if total_uncompressed > MAX_UNCOMPRESSED_BYTES:
            raise InvalidArchive("uncompressed_limit_exceeded")
        if info.file_size > 0 and info.compress_size == 0:
            raise InvalidArchive("invalid_compression_size")
        if info.compress_size > 0 and info.file_size / info.compress_size > MAX_COMPRESSION_RATIO:
            raise InvalidArchive("compression_ratio_exceeded")
        key = name.casefold()
        if key in seen_names:
            normalized.append((index, name, info, None, "duplicate_entry"))
            continue
        seen_names.add(key)
        extension = os.path.splitext(name)[1].lower()
        if extension not in ALLOWED_EXTENSIONS:
            normalized.append((index, name, info, None, "unsupported_file_type"))
            continue
        image_count += 1
        if image_count > MAX_IMAGES:
            normalized.append((index, name, info, None, "image_count_limit_exceeded"))
        elif info.file_size > MAX_IMAGE_BYTES:
            normalized.append((index, name, info, None, "image_size_limit_exceeded"))
        else:
            normalized.append((index, name, info, extension, None))
    return normalized, total_uncompressed


def _entry_identity(batch_id, index, normalized_name):
    identity = f"{index}:{normalized_name.casefold()}"
    entry_key = hashlib.sha256(identity.encode("utf-8")).hexdigest()
    batch_uuid = uuid.UUID(batch_id)
    photo_id = uuid.uuid5(batch_uuid, identity).hex
    return entry_key, photo_id


def _validate_image(data, extension):
    if extension in (".jpg", ".jpeg"):
        if not data.startswith(JPEG_SIGNATURE):
            raise ValueError("image_signature_mismatch")
    elif not data.startswith(PNG_SIGNATURE):
        raise ValueError("image_signature_mismatch")
    try:
        with Image.open(__import__("io").BytesIO(data)) as image:
            if image.format not in ("JPEG", "PNG"):
                raise ValueError("unsupported_image_format")
            image.verify()
    except (UnidentifiedImageError, OSError, Image.DecompressionBombError, Image.DecompressionBombWarning) as exc:
        raise ValueError("corrupt_image") from exc


def _extract_capture_time(data):
    try:
        with Image.open(__import__("io").BytesIO(data)) as image:
            exif = image.getexif()
            value = exif.get(36867) or exif.get(36868) or exif.get(306)
            if not value:
                return utc_now()
            captured = datetime.strptime(str(value), "%Y:%m:%d %H:%M:%S")
            offset = exif.get(36881)
            if offset:
                text = str(offset).strip()
                if len(text) == 6 and text[0] in ("+", "-") and text[3] == ":":
                    from datetime import timedelta
                    sign = 1 if text[0] == "+" else -1
                    hours, minutes = int(text[1:3]), int(text[4:6])
                    captured = captured.replace(
                        tzinfo=timezone(sign * timedelta(hours=hours, minutes=minutes)))
                else:
                    captured = captured.replace(tzinfo=timezone.utc)
            else:
                captured = captured.replace(tzinfo=timezone.utc)
            return captured.astimezone(timezone.utc).isoformat()
    except (ValueError, TypeError, OSError, UnidentifiedImageError):
        return utc_now()


def _to_jpeg(data):
    with Image.open(__import__("io").BytesIO(data)) as image:
        normalized = ImageOps.exif_transpose(image).convert("RGB")
        output = __import__("io").BytesIO()
        normalized.save(output, format="JPEG", quality=92, optimize=True)
        return output.getvalue()


def _call_register_photo(batch_id, event_id, photo_id, uploader_id, original_filename, created_at):
    key = f"eventos/{event_id}/guests/{uploader_id}/private/{photo_id}.jpg"
    payload = {
        "s3KeyOriginal": key,
        "createdAt": created_at,
        "originalFilename": os.path.basename(original_filename),
    }
    event = urllib.parse.quote(event_id, safe="")
    photo = urllib.parse.quote(photo_id, safe="")
    batch = urllib.parse.quote(batch_id, safe="")
    request = urllib.request.Request(
        f"{os.environ['BACKEND_BASE_URL']}/internal/photo-batches/{batch}/events/{event}/photos/{photo}/recover",
        data=json.dumps(payload).encode(),
        headers={
            "Authorization": _internal_auth_header(),
            "Content-Type": "application/json",
        },
        method="POST",
    )
    with urllib.request.urlopen(request, timeout=45) as response:
        if response.status >= 300:
            raise RuntimeError(f"photo registration failed with {response.status}")
    return key


def _call_progress(batch_id):
    batch = urllib.parse.quote(batch_id, safe="")
    request = urllib.request.Request(
        f"{os.environ['BACKEND_BASE_URL']}/internal/photo-batches/{batch}/progress",
        data=b"",
        headers={"Authorization": _internal_auth_header()},
        method="POST",
    )
    with urllib.request.urlopen(request, timeout=20) as response:
        if response.status >= 300:
            raise RuntimeError(f"photo batch progress update failed with {response.status}")


def _process_entry(batch, zip_file, index, name, info, extension, entry_key, photo_id, on_progress):
    entries = dynamodb.Table(os.environ["BATCH_ENTRIES_TABLE"])
    if entries.get_item(
        Key={"batchId": batch["batchId"], "entryKey": entry_key},
        ConsistentRead=True,
    ).get("Item"):
        return
    try:
        with zip_file.open(info, "r") as stream:
            data = stream.read(MAX_IMAGE_BYTES + 1)
        if len(data) != info.file_size or len(data) > MAX_IMAGE_BYTES:
            if _record_entry(batch["batchId"], entry_key, photo_id, name, "SKIPPED", "image_size_limit_exceeded"):
                on_progress()
            return
        _validate_image(data, extension)
    except (zipfile.BadZipFile, RuntimeError, OSError, ValueError) as exc:
        reason = str(exc) if str(exc) in {
            "image_signature_mismatch",
            "unsupported_image_format",
            "corrupt_image",
            "image_size_limit_exceeded",
        } else "corrupt_or_unsupported_image"
        if _record_entry(batch["batchId"], entry_key, photo_id, name, "SKIPPED", reason):
            on_progress()
        return

    captured_at = _extract_capture_time(data)
    jpeg_data = _to_jpeg(data)
    original_key = f"eventos/{batch['eventId']}/guests/{batch['uploaderUserId']}/private/{photo_id}.jpg"
    s3.put_object(
        Bucket=os.environ["PHOTO_BUCKET"],
        Key=original_key,
        Body=jpeg_data,
        ContentType="image/jpeg",
        Metadata={"batch-id": batch["batchId"], "batch-entry-id": entry_key},
    )
    _call_register_photo(
        batch["batchId"], batch["eventId"], photo_id, batch["uploaderUserId"], name, captured_at)
    if _record_entry(batch["batchId"], entry_key, photo_id, name, "COMPLETED"):
        on_progress()


def _process_batch(job):
    table = dynamodb.Table(os.environ["BATCH_TABLE"])
    response = table.get_item(Key={"batchId": job["batchId"]}, ConsistentRead=True)
    batch = response.get("Item")
    if not batch:
        raise RuntimeError("photo batch record not found")
    if batch["status"] in ("COMPLETED", "PARTIAL", "FAILED", "CANCELLED"):
        return
    if int(batch.get("compressedSizeBytes", 0)) > MAX_COMPRESSED_BYTES:
        _mark_batch(job["batchId"], "FAILED", errorSummary="compressed_size_limit_exceeded")
        return
    _mark_batch(job["batchId"], "PROCESSING")
    _internal_auth_header()
    progress_lock = threading.Lock()
    progress_count = 0

    def notify_progress():
        nonlocal progress_count
        with progress_lock:
            progress_count += 1
            if progress_count % 20:
                return
        try:
            _call_progress(job["batchId"])
        except Exception as exc:
            print(json.dumps({"photo_batch_progress_error": type(exc).__name__, "batchId": job["batchId"]}))

    with tempfile.NamedTemporaryFile(prefix="ones-photo-batch-", suffix=".zip") as local_zip:
        s3.download_file(os.environ["STAGING_BUCKET"], job["objectKey"], local_zip.name)
        if os.path.getsize(local_zip.name) > MAX_COMPRESSED_BYTES:
            raise InvalidArchive("compressed_size_limit_exceeded")
        with open(local_zip.name, "rb") as header:
            if header.read(4)[:2] != b"PK":
                raise InvalidArchive("invalid_zip_signature")
        try:
            with zipfile.ZipFile(local_zip.name, "r") as archive:
                entries, total_uncompressed = _validate_archive(archive)
                table.update_item(
                    Key={"batchId": job["batchId"]},
                    UpdateExpression="SET totalEntries = :total, updatedAt = :now",
                    ExpressionAttributeValues={":total": len(entries), ":now": utc_now()},
                )
                futures = []
                with ThreadPoolExecutor(max_workers=MAX_WORKERS) as pool:
                    for index, name, info, extension, error in entries:
                        entry_key, photo_id = _entry_identity(job["batchId"], index, name)
                        if error:
                            if _record_entry(job["batchId"], entry_key, photo_id, name, "SKIPPED", error):
                                notify_progress()
                        else:
                            futures.append(pool.submit(
                                _process_entry, batch, archive, index, name, info,
                                extension, entry_key, photo_id, notify_progress))
                    for future in as_completed(futures):
                        future.result()
        except zipfile.BadZipFile as exc:
            raise InvalidArchive("corrupt_zip_archive") from exc

    batch = table.get_item(Key={"batchId": job["batchId"]}, ConsistentRead=True)["Item"]
    failed = int(batch.get("failedCount", 0))
    skipped = int(batch.get("skippedCount", 0))
    final_status = "PARTIAL" if failed or skipped else "COMPLETED"
    _mark_batch(job["batchId"], final_status)
    try:
        _call_progress(job["batchId"])
    except Exception as exc:
        print(json.dumps({"photo_batch_progress_error": type(exc).__name__, "batchId": job["batchId"]}))
    s3.delete_object(Bucket=os.environ["STAGING_BUCKET"], Key=job["objectKey"])
    _emit_metrics(batch, final_status)


def _emit_metrics(batch, status):
    try:
        cloudwatch.put_metric_data(
            Namespace="Ones/PhotoBatchImport",
            MetricData=[
                {
                    "MetricName": "BatchesCompleted",
                    "Dimensions": [{"Name": "Status", "Value": status}],
                    "Value": 1,
                    "Unit": "Count",
                },
                {
                    "MetricName": "PhotosAccepted",
                    "Dimensions": [{"Name": "Status", "Value": status}],
                    "Value": int(batch.get("acceptedCount", 0)),
                    "Unit": "Count",
                },
            ],
        )
    except Exception:
        print(json.dumps({"metric_emit_failed": True, "batchId": batch["batchId"]}))


def _handle_dlq(job):
    table = dynamodb.Table(os.environ["BATCH_TABLE"])
    batch = table.get_item(Key={"batchId": job["batchId"]}, ConsistentRead=True).get("Item")
    if batch and batch["status"] not in ("COMPLETED", "PARTIAL", "CANCELLED"):
        _mark_batch(job["batchId"], "FAILED", errorSummary="retries_exhausted")
        try:
            _call_progress(job["batchId"])
        except Exception as exc:
            print(json.dumps({"photo_batch_progress_error": type(exc).__name__, "batchId": job["batchId"]}))


def handler(event, context):
    failures = []
    for record in event.get("Records", []):
        try:
            job = json.loads(record["body"])
            is_dlq = "photo-batch-import-dlq" in record.get("eventSourceARN", "")
            if is_dlq:
                _handle_dlq(job)
            else:
                _process_batch(job)
        except InvalidArchive as exc:
            try:
                job = json.loads(record["body"])
                _mark_batch(job["batchId"], "FAILED", errorSummary=str(exc)[:300])
                try:
                    _call_progress(job["batchId"])
                except Exception as progress_error:
                    print(json.dumps({
                        "photo_batch_progress_error": type(progress_error).__name__,
                        "batchId": job["batchId"],
                    }))
                s3.delete_object(Bucket=os.environ["STAGING_BUCKET"], Key=job["objectKey"])
            except Exception:
                failures.append({"itemIdentifier": record["messageId"]})
        except Exception as exc:
            print(json.dumps({
                "photo_batch_error": type(exc).__name__,
                "messageId": record.get("messageId"),
            }))
            failures.append({"itemIdentifier": record["messageId"]})
    return {"batchItemFailures": failures}
