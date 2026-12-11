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


def load_worker_ast():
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

    return ast.parse("\n".join(python_lines))


def load_worker_helper(name):
    source = load_worker_ast()
    helper = next(
        node
        for node in source.body
        if isinstance(node, ast.FunctionDef) and node.name == name
    )
    module = ast.Module(body=[helper], type_ignores=[])
    namespace = {"Decimal": Decimal}
    exec(compile(module, str(TEMPLATE_PATH), "exec"), namespace)
    return namespace[name]


class MasterEventWorkerConfidenceTest(unittest.TestCase):
    def test_rekognition_float_is_converted_to_dynamodb_decimal(self):
        convert = load_worker_helper("ddb_number")

        confidence = convert(98.75)

        self.assertIsInstance(confidence, Decimal)
        self.assertEqual(Decimal("98.75"), confidence)

    def test_detection_item_persists_converted_confidence(self):
        source = load_worker_ast()
        detect = next(
            node
            for node in source.body
            if isinstance(node, ast.FunctionDef) and node.name == "detect"
        )
        converted_confidence = any(
            isinstance(key, ast.Constant)
            and key.value == "confidence"
            and isinstance(value, ast.Call)
            and isinstance(value.func, ast.Name)
            and value.func.id == "ddb_number"
            for dictionary in ast.walk(detect)
            if isinstance(dictionary, ast.Dict)
            for key, value in zip(dictionary.keys, dictionary.values)
        )

        self.assertTrue(converted_confidence)

    def test_duplicate_analysis_is_ignored_while_lease_is_active(self):
        lease_is_active = load_worker_helper("analysis_lease_active")

        self.assertTrue(lease_is_active({"leaseUntil": 1100}, 1000))
        self.assertFalse(lease_is_active({"leaseUntil": 1000}, 1000))


if __name__ == "__main__":
    unittest.main()
