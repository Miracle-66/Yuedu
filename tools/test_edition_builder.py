import json
import tempfile
import unittest
from pathlib import Path

from edition_builder import (
    build_edition,
    compile_body,
    load_rules,
    migrate_offset,
    migrate_range,
    normalize_v1,
    validate_unchanged_ranges,
    write_edition,
)

RULES = [
    {"id": "drop-footer", "priority": 1, "target": "body", "find": "广告行", "put": ""},
    {"id": "fix-name", "priority": 2, "target": "body", "find": "阿明", "put": "小明同学"},
    {"id": "no-chain", "priority": 3, "target": "body", "find": "同学", "put": "朋友"},
]


class EditionBuilderTest(unittest.TestCase):
    def test_v3_example_mapping(self):
        result = build_edition("广告行甲阿明乙", RULES)
        self.assertEqual(result["nextText"], "甲小明同学乙")
        self.assertEqual(result["changes"]["ranges"], [[3, 4, 0], [6, 7, 5]])
        self.assertEqual(result["manifest"]["totalUnits"], 6)
        self.assertEqual(result["manifest"]["parentTotalUnits"], 7)
        self.assertEqual(
            result["manifest"]["bakedRuleIds"],
            ["drop-footer", "fix-name"],
        )

    def test_surrogate_pair_offsets_are_utf16(self):
        raw = "甲𠀀广告行乙"
        result = build_edition(raw, RULES)
        self.assertEqual(result["nextText"], "甲𠀀乙")
        self.assertEqual(result["manifest"]["parentTotalUnits"], 7)
        self.assertEqual(result["manifest"]["totalUnits"], 4)
        ranges = result["changes"]["ranges"]
        self.assertTrue(all(isinstance(v, int) for row in ranges for v in row))

    def test_approved_rule_subset(self):
        result = build_edition(
            "广告行甲阿明乙",
            RULES,
            approved_rule_ids=["fix-name"],
        )
        self.assertEqual(result["nextText"], "广告行甲小明同学乙")
        self.assertEqual(result["manifest"]["bakedRuleIds"], ["fix-name"])

    def test_rejects_invalid_rules_and_empty_output(self):
        with self.assertRaises(ValueError):
            compile_body("甲", [{**RULES[0], "find": ""}])
        with self.assertRaises(ValueError):
            compile_body("甲", [RULES[0], RULES[0]])
        with self.assertRaises(ValueError):
            compile_body("甲", [{**RULES[0], "find": "甲\n"}])
        with self.assertRaises(ValueError):
            build_edition("广告行", RULES)
        with self.assertRaises(ValueError):
            build_edition("甲", RULES, approved_rule_ids=["missing"])

    def test_rule_priority_and_non_chain(self):
        result = build_edition("阿明同学", RULES)
        self.assertEqual(result["nextText"], "小明同学朋友")
        raw = "甲乙丙"
        patches = compile_body(
            raw,
            [
                {**RULES[1], "find": "甲乙"},
                {**RULES[0], "find": "乙丙"},
            ],
        )
        self.assertEqual(build_edition(raw, [])["nextText"], raw)
        self.assertEqual(len(patches), 1)
        self.assertEqual(patches[0]["original"], "乙丙")

    def test_rules_file_with_v3_cases_and_file_write(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            rules_file = root / "rules.json"
            rules_file.write_text(
                json.dumps({"profile": "yuedu-literal-1", "rules": RULES}),
                encoding="utf-8",
            )
            rules = load_rules(rules_file)
            source = root / "book.txt"
            source.write_bytes("\ufeff广告行甲阿明乙".encode("utf-8"))
            output = root / "book-clean.txt"
            result = write_edition(source, output, rules)
            self.assertEqual(output.read_text(encoding="utf-8"), "\ufeff甲小明同学乙")
            self.assertEqual(
                result["manifest"]["parentContentHash"],
                build_edition(
                    "\ufeff广告行甲阿明乙", rules
                )["manifest"]["parentContentHash"],
            )
            manifest = json.loads(
                (root / "book-clean.manifest.json").read_text(encoding="utf-8")
            )
            changes = json.loads(
                (root / "book-clean.changes.json").read_text(encoding="utf-8")
            )
            self.assertEqual(len(manifest["contentHash"]), 64)
            self.assertTrue(changes["ranges"])
            with self.assertRaises(ValueError):
                write_edition(source, source, rules)

    def test_unchanged_ranges_migration(self):
        ranges = [[3, 4, 0], [6, 7, 5]]
        self.assertEqual(
            migrate_offset(ranges, 6, 7, 6),
            {"status": "exact", "offset": 5},
        )
        self.assertEqual(
            migrate_offset(ranges, 3, 7, 6),
            {"status": "exact", "offset": 0},
        )
        self.assertEqual(
            migrate_offset(ranges, 7, 7, 6),
            {"status": "exact", "offset": 6},
        )
        for offset in (1, 4, 5):
            self.assertEqual(
                migrate_offset(ranges, offset, 7, 6),
                {"status": "review"},
            )
        self.assertEqual(
            migrate_range(ranges, 3, 4, 7, 6),
            {"status": "exact", "lo": 0, "hi": 1},
        )
        self.assertEqual(
            migrate_range(ranges, 6, 7, 7, 6),
            {"status": "exact", "lo": 5, "hi": 6},
        )
        self.assertEqual(
            migrate_range(ranges, 0, 3, 7, 6),
            {"status": "review"},
        )
        with self.assertRaises(ValueError):
            validate_unchanged_ranges([[4, 3, 0]])
        with self.assertRaises(ValueError):
            validate_unchanged_ranges([[3, 5, 0], [4, 6, 2]])
        with self.assertRaises(ValueError):
            validate_unchanged_ranges([[3, 5, 0], [6, 8, 1]])
        with self.assertRaises(ValueError):
            migrate_offset(ranges, -1, 7, 6)
        with self.assertRaises(ValueError):
            migrate_offset(ranges, 8, 7, 6)
        with self.assertRaises(ValueError):
            migrate_range(ranges, 3, 3, 7, 6)


if __name__ == "__main__":
    unittest.main()
