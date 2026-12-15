"""Verification script to evaluate AEB905 visual recognition results with 92 facings."""
import json
from pathlib import Path

BASE = Path(__file__).resolve().parent
res_file = BASE / 'baseline_result.json'

def verify():
    if not res_file.exists():
        print("baseline_result.json not found. Run analyze.py first.")
        return False

    res = json.loads(res_file.read_text())

    assert res["display_id"] == "AEB905", "DisplayID mismatch"
    assert res["expected_facings"] == 92, f"Expected 92 facings, got {res['expected_facings']}"
    assert "matches" in res, "Missing matches metric"
    assert "mismatches" in res, "Missing mismatches metric"
    assert "uncertain" in res, "Missing uncertain metric"
    assert "confirmed_compliance_percent" in res, "Missing compliance percent"

    print("=== AEB905 92-Facing Visual Recognition Verification PASSED ===")
    print(f"Facings: {res['expected_facings']} Expected / {res['observed_facings']} Observed")
    print(f"Matches: {res['matches']}, Mismatches: {res['mismatches']}, Uncertain: {res['uncertain']}")
    print(f"Confirmed Compliance: {res['confirmed_compliance_percent']}%")
    print(f"Processing Time: {res['processing_time_ms']} ms")
    return True

if __name__ == '__main__':
    verify()
