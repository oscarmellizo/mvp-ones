import ast
import unittest
from pathlib import Path


TEMPLATE_PATH = (
    Path(__file__).resolve().parents[1]
    / "cloudformation"
    / "backend"
    / "all.yml"
)


def load_table_name_parser():
    template = TEMPLATE_PATH.read_text(encoding="utf-8")
    resource_start = template.index("  MasterEventDispatcher:\n")
    resource_end = template.index("  MasterPhotoStreamMapping:\n", resource_start)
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
    parser = next(
        node
        for node in source.body
        if isinstance(node, ast.FunctionDef)
        and node.name == "table_name_from_stream_arn"
    )
    module = ast.Module(body=[parser], type_ignores=[])
    namespace = {}
    exec(compile(module, str(TEMPLATE_PATH), "exec"), namespace)
    return namespace["table_name_from_stream_arn"]


class MasterEventDispatcherArnTest(unittest.TestCase):
    def test_extracts_table_names_from_dynamodb_stream_arns(self):
        parse_table_name = load_table_name_parser()
        for table_name in (
            "ones-dev-photos",
            "ones-dev-master-approvals",
            "ones-dev-master-detections",
            "ones-dev-master-transfers",
        ):
            with self.subTest(table=table_name):
                arn = (
                    "arn:aws:dynamodb:us-east-1:743338489837:table/"
                    f"{table_name}/stream/2026-12-05T16:47:36.733"
                )
                self.assertEqual(table_name, parse_table_name(arn))

    def test_rejects_arn_without_dynamodb_table_resource(self):
        parse_table_name = load_table_name_parser()
        with self.assertRaisesRegex(ValueError, "invalid DynamoDB stream ARN"):
            parse_table_name("arn:aws:dynamodb:us-east-1:123456789012:stream/test")


if __name__ == "__main__":
    unittest.main()
