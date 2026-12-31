#!/usr/bin/env python3
"""compare.py, the contract check's comparison, on small recorded replies: a keep-alive changes nothing, a different
reply still fails. No model, no phone."""
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

COMPARE = Path(__file__).resolve().parents[2] / "native" / "tests" / "contract" / "compare.py"
PING = ":\n\n"


def reply(text):
    delta = {"choices": [{"index": 0, "delta": {"content": text}, "finish_reason": "stop"}]}
    return [f"data: {json.dumps(delta)}\n\n", "data: [DONE]\n\n"]


class ContractCompareTest(unittest.TestCase):
    def compare(self, a, b):
        with tempfile.TemporaryDirectory() as tmp:
            for side, chunks in (("a", a), ("b", b)):
                folder = Path(tmp, side)
                folder.mkdir()
                lines = [json.dumps({"t_us": i, "data": c}) for i, c in enumerate(chunks)]
                (folder / "t2-01-plain.jsonl").write_text("\n".join(lines) + "\n")
                (folder / "summary.jsonl").write_text(json.dumps({"id": "t2-01-plain", "status": 200}) + "\n")
            return subprocess.run([sys.executable, str(COMPARE), f"{tmp}/a", f"{tmp}/b"], capture_output=True, text=True)

    def test_a_keep_alive_before_or_inside_a_reply_is_no_difference(self):
        plain = reply("Paris")
        for pinged in ([PING, *plain], [plain[0], PING, plain[1]]):
            result = self.compare(plain, pinged)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
            self.assertIn("1/1 identical", result.stdout)

    def test_a_different_reply_after_a_keep_alive_still_fails(self):
        result = self.compare(reply("Paris"), [PING, *reply("Rome")])
        self.assertEqual(result.returncode, 1)
        self.assertIn("DIFF    t2-01-plain", result.stdout)


if __name__ == "__main__":
    unittest.main()
