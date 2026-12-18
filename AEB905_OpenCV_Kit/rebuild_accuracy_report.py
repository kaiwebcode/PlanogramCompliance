import json
from pathlib import Path

BASE = Path(__file__).resolve().parent
baseline = json.loads((BASE / 'baseline_result.json').read_text())
eval_cases = json.loads((BASE / 'audit_12_cases.json').read_text())
neg_tests = json.loads((BASE / 'audit_9_negative_tests.json').read_text())

print("=== REBUILT AEB905 ACCURACY METRICS ===")
print(f"Total Catalogue SKU Records: {baseline['total_catalogue_records']}")
print(f"Total Expected Facings     : {baseline['expected_facings']}")
print(f"Detected Observed Facings   : {baseline['observed_facings']}")
print(f"Family Compliance          : {baseline['family_compliance_percent']}% (Matches: {baseline['family_matches']}, Mismatches: {baseline['family_mismatches']}, Uncertain: {baseline['family_uncertain']})")
print(f"Exact SKU Compliance       : {baseline['exact_sku_compliance_percent']}% (Matches: {baseline['exact_sku_matches']}, Mismatches: {baseline['exact_sku_mismatches']}, Uncertain: {baseline['exact_sku_uncertain']})")

print("\n12-Product Verified Dataset Breakdown:")
verified_correct = sum(1 for c in eval_cases if c['correct_against_verified'])
print(f"  Verified Correct Predictions: {verified_correct} / 12 ({verified_correct/12*100:.2f}%)")

print("\nNegative Tests Summary:")
for nt in neg_tests:
    out = nt['output']
    print(f"  {nt['test']}: Verdict={out.get('exact_sku_verdict', out.get('status'))}, Obs={out.get('observed_product_name')}")
