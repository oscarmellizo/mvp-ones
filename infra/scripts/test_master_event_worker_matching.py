import ast
import unittest
from decimal import Decimal
from pathlib import Path


TEMPLATE_PATH = (
    Path(__file__).resolve().parents[1]
    / "cloudformation"
    / "backend"
    / "all.yml"
)


def load_worker_function(name, namespace):
    template = TEMPLATE_PATH.read_text(encoding="utf-8")
    resource_start = template.index("  MasterEventWorker:\n")
    resource_end = template.index("  MasterPipelineWorkerMapping:\n", resource_start)
    resource = template[resource_start:resource_end]
    code_marker = "        ZipFile: |\n"
    code_start = resource.index(code_marker) + len(code_marker)

    python_lines = []
    for line in resource[code_start:].splitlines():
        if not line.strip():
            python_lines.append("")
            continue
        if not line.startswith("          "):
            break
        python_lines.append(line[10:])

    source = ast.parse("\n".join(python_lines))
    function = next(
        node
        for node in source.body
        if isinstance(node, ast.FunctionDef) and node.name == name
    )
    module = ast.Module(body=[function], type_ignores=[])
    exec(compile(module, str(TEMPLATE_PATH), "exec"), namespace)
    return namespace[name]


class FakeTable:
    def __init__(self, item):
        self.item = item

    def get_item(self, **_kwargs):
        return {"Item": self.item}


class MasterEventWorkerMatchingTest(unittest.TestCase):
    def test_query_matches_finds_approved_clone_and_creates_transfer(self):
        detection = {
            "detectionId": "detection-1",
            "masterEventId": "master-1",
            "photoId": "photo-1",
            "bibNumber": "9811",
            "status": "MATCHABLE",
            "capturedAt": "2026-12-11T21:23:22Z",
            "s3KeyOriginal": "events/master-1/photo-1.jpg",
            "confidence": Decimal("100"),
        }
        approval = {
            "cloneEventId": "clone-1",
            "requestId": "request-1",
        }
        approvals = FakeTable(approval)
        detections = FakeTable(detection)
        query_calls = []
        transfers = []

        def query_all(table, partition, start_key):
            query_calls.append((table, partition, start_key))
            return {"Items": [approval]}

        match_task = load_worker_function(
            "match_task",
            {
                "approvals": approvals,
                "detections": detections,
                "query_all": query_all,
                "create_transfer": lambda *args: transfers.append(args),
            },
        )

        match_task(
            {
                "type": "query_matches",
                "sourceType": "match_detection",
                "sourceId": "detection-1",
                "shard": 3,
            }
        )

        self.assertEqual(
            [(approvals, "MASTER#master-1#BIB#9811#SHARD#3", None)],
            query_calls,
        )
        self.assertEqual(
            [
                (
                    "master-1",
                    "photo-1",
                    "clone-1",
                    "request-1",
                    "9811",
                    "2026-12-11T21:23:22Z",
                    "events/master-1/photo-1.jpg",
                    "detection-1",
                    Decimal("100"),
                )
            ],
            transfers,
        )


if __name__ == "__main__":
    unittest.main()
