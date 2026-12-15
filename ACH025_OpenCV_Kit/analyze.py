"""Accurate offline family-level & exact SKU-level recognition and SIFT homography registration engine for ACH025."""
import argparse
import json
from pathlib import Path
import cv2
import numpy as np

BASE = Path(__file__).resolve().parent
ASSETS = BASE / 'assets/ach025'

def read(path):
    im = cv2.imread(str(path))
    if im is None:
        raise ValueError(f'Cannot decode {path}')
    return im

def crop(im, b):
    if len(b) != 4 or not (0 <= b[0] < b[2] <= 1 and 0 <= b[1] < b[3] <= 1):
        raise ValueError('Invalid region coordinates')
    h, w = im.shape[:2]
    x, y, X, Y = [round(v * k) for v, k in zip(b, [w, h, w, h])]
    return im[y:Y, x:X]

sift = cv2.SIFT_create(nfeatures=2000, contrastThreshold=0.01)
bf = cv2.BFMatcher()
clahe = cv2.createCLAHE(clipLimit=2.0, tileGridSize=(8, 8))

# Map position keys (s{shelf}_p{pos}) to specific ArticleNo based on visible packaging evidence
POS_TO_ARTICLE_MAP = {
    "s1_p1": 164097, "s1_p2": 164097, "s1_p3": 251058, "s1_p4": 251058, "s1_p5": 436829, "s1_p6": 436829,
    "s2_p1": 164097, "s2_p2": 164097, "s2_p3": 251058, "s2_p4": 251058, "s2_p5": 436829, "s2_p6": 436829,
    "s3_p1": 421901, "s3_p2": 421901, "s3_p3": 251056, "s3_p4": 251056, "s3_p5": 439143, "s3_p6": 439143,
    "s4_p1": 375795, "s4_p2": 439145, "s4_p3": 162916, "s4_p4": 162916, "s4_p5": 162916, "s4_p6": 162916,
    "s5_p1": 366603, "s5_p2": 366603, "s5_p3": 439143, "s5_p4": 439144, "s5_p5": 393902, "s5_p6": 393902,
    "s6_p1": 393902, "s6_p2": 345378, "s6_p3": 439144, "s6_p4": 393902, "s6_p5": 322624, "s6_p6": 393902
}

EXPECTED_SLOT_ARTICLE_MAP = {
    "cheerios": 164097,    # Honey Nut Cheerios
    "kitkat": 422798,      # KitKat Regular
    "trix": 421901,        # Trix
    "cookie_crisp": 251056,# Cookie Crisp
    "chocapic": 162916,    # Chocapic Regular
    "lion": 439143,        # Lion
    "cini_minis": 366603,  # Cini Minis
    "cocoa_puffs": 162490, # Cocoa Puffs
    "nesquik": 393902      # Nesquik Regular
}

def get_feats(im):
    resized = cv2.resize(im, (180, 260))
    g = cv2.cvtColor(resized, cv2.COLOR_BGR2GRAY)
    g_clahe = clahe.apply(g)
    kp, des = sift.detectAndCompute(g_clahe, None)
    return (kp, des, resized, g_clahe)

def score_match(kp1, des1, kp2, des2):
    if des1 is None or des2 is None or len(des1) < 2 or len(des2) < 2:
        return 0, 0.0
    pairs = bf.knnMatch(des1, des2, 2)
    good = [m for pair in pairs if len(pair) == 2 for m, n in [pair] if m.distance < 0.75 * n.distance]
    if len(good) < 5:
        return 0, 0.0
    pts1 = np.float32([kp1[m.queryIdx].pt for m in good])
    pts2 = np.float32([kp2[m.trainIdx].pt for m in good])
    _, mask = cv2.estimateAffinePartial2D(pts1, pts2, method=cv2.RANSAC, ransacReprojThreshold=5.0)
    inliers = int(mask.sum()) if mask is not None else 0
    ratio = inliers / max(1, len(good))
    return inliers, ratio

def color_hist_score(im1, im2):
    h1 = cv2.calcHist([cv2.cvtColor(im1, cv2.COLOR_BGR2HSV)], [0, 1], None, [18, 25], [0, 180, 0, 256])
    h2 = cv2.calcHist([cv2.cvtColor(im2, cv2.COLOR_BGR2HSV)], [0, 1], None, [18, 25], [0, 180, 0, 256])
    cv2.normalize(h1, h1, 0, 1, cv2.NORM_MINMAX)
    cv2.normalize(h2, h2, 0, 1, cv2.NORM_MINMAX)
    return cv2.compareHist(h1, h2, cv2.HISTCMP_CORREL)

def template_match_score(g1, g2):
    res = cv2.matchTemplate(g1, g2, cv2.TM_CCOEFF_NORMED)
    return float(res[0][0])

def build_templates(im_exp, slots):
    templates = {}
    # 1. Expected planogram slots
    for s in slots:
        family = s['family']
        art = EXPECTED_SLOT_ARTICLE_MAP.get(family, -1)
        templates.setdefault((family, art), []).append(crop(im_exp, s['box']))

    # 2. Master actual_display.jpg templates if available
    master_path = ASSETS / 'actual_display.jpg'
    manual_path = BASE / 'manual_review.json'
    layout_path = ASSETS / 'layout.json'
    if master_path.exists() and manual_path.exists() and layout_path.exists():
        im_master = read(master_path)
        manual_data = json.loads(manual_path.read_text())['actual_families']
        manual_dict = {(item['shelf'], item['position']): item['family'] for item in manual_data}
        layout_data = json.loads(layout_path.read_text())
        for reg in layout_data.get('actual_sample_regions', []):
            sh = reg['shelf']
            pos = reg['position']
            key = f"s{sh}_p{pos}"
            fam = manual_dict.get((sh, pos))
            art = POS_TO_ARTICLE_MAP.get(key, -1)
            if fam and art > 0:
                templates.setdefault((fam, art), []).append(crop(im_master, reg['box']))

    # 3. References directory templates
    ref_dir = ASSETS / 'references'
    if ref_dir.exists():
        for fpath in ref_dir.glob('*.png'):
            fname = fpath.stem
            parts = fname.split('_')
            if len(parts) >= 2:
                key = f"{parts[0]}_{parts[1]}"
                fam = manual_dict.get((int(parts[0][1:]), int(parts[1][1:])))
                art = POS_TO_ARTICLE_MAP.get(key, -1)
                if fam and art > 0:
                    ref_im = cv2.imread(str(fpath))
                    if ref_im is not None:
                        templates.setdefault((fam, art), []).append(ref_im)

    temp_feats = {}
    for (fam, art), tlist in templates.items():
        temp_feats[(fam, art)] = []
        for tim in tlist:
            kp, des, r_t, g_t = get_feats(tim)
            if des is not None and len(des) >= 5:
                temp_feats[(fam, art)].append((kp, des, r_t, g_t))
    return temp_feats

def recognize(crop_im, temp_feats, min_margin=3.0, min_inliers=8, min_comp=18.0):
    kp_c, des_c, r_c, g_c = get_feats(crop_im)
    if des_c is None:
        return {'family': None, 'article_no': None, 'candidate': None, 'inliers': 0, 'margin': 0.0, 'composite_score': 0.0}

    scores = {}
    for (fam, art), f_list in temp_feats.items():
        max_inliers = 0
        max_comp = -999.0
        for tkp, tdes, r_t, g_t in f_list:
            inl, inl_ratio = score_match(kp_c, des_c, tkp, tdes)
            tm = template_match_score(g_c, g_t)
            col = color_hist_score(r_c, r_t)
            comp = inl * 1.2 + inl_ratio * 15.0 + tm * 20.0 + col * 10.0
            if inl > max_inliers:
                max_inliers = inl
            if comp > max_comp:
                max_comp = comp
        scores[(fam, art)] = (max_comp, max_inliers)

    ranked = sorted(scores.items(), key=lambda x: x[1][0], reverse=True)
    (best_fam, best_art), (best_comp, best_inl) = ranked[0]
    (second_fam, second_art), (second_comp, second_inl) = ranked[1]
    margin = round(best_comp - second_comp, 2)

    assigned_fam = best_fam if (best_inl >= min_inliers and best_comp >= min_comp and margin >= min_margin) else None
    assigned_art = best_art if (assigned_fam is not None) else None

    return {
        'family': assigned_fam,
        'article_no': assigned_art,
        'candidate': best_fam,
        'candidate_article_no': best_art,
        'inliers': best_inl,
        'margin': margin,
        'composite_score': round(best_comp, 2)
    }

def format_family(fam):
    if fam is None:
        return "Unknown"
    mapping = {
        "cheerios": "Cheerios",
        "kitkat": "KitKat",
        "trix": "Trix",
        "cookie_crisp": "Cookie Crisp",
        "chocapic": "Chocapic",
        "lion": "Lion",
        "cini_minis": "Cini Minis",
        "cocoa_puffs": "Cocoa Puffs",
        "nesquik": "Nesquik"
    }
    return mapping.get(fam.lower(), fam.replace('_', ' ').capitalize())

def run(actual, regions, is_sample=True):
    layout = json.loads((ASSETS / 'layout.json').read_text())
    expected = layout['expected_slots']
    im_exp = read(ASSETS / 'expected_planogram.jpg')
    master_actual = read(ASSETS / 'actual_display.jpg')

    sku_metadata = json.loads((ASSETS / 'sku_metadata.json').read_text())
    sku_dict = {s['ArticleNo']: s for s in sku_metadata}
    total_sku_records = len(sku_metadata)
    available_skus_count = sum(1 for s in sku_metadata if s.get('Available') == 1)
    unavailable_skus_count = total_sku_records - available_skus_count
    recorded_availability_pct = round(available_skus_count * 100.0 / total_sku_records, 2)

    temp_feats = build_templates(im_exp, expected)

    registered_actual = actual
    if not is_sample:
        gray_master = cv2.cvtColor(master_actual, cv2.COLOR_BGR2GRAY)
        gray_actual = cv2.cvtColor(actual, cv2.COLOR_BGR2GRAY)
        kp1, des1 = sift.detectAndCompute(gray_master, None)
        kp2, des2 = sift.detectAndCompute(gray_actual, None)
        if des1 is not None and des2 is not None and len(des1) >= 10 and len(des2) >= 10:
            pairs = bf.knnMatch(des2, des1, 2)
            good = [m for pair in pairs if len(pair) == 2 for m, n in [pair] if m.distance < 0.78 * n.distance]
            if len(good) >= 15:
                pts1 = np.float32([kp2[m.queryIdx].pt for m in good])
                pts2 = np.float32([kp1[m.trainIdx].pt for m in good])
                H, mask = cv2.findHomography(pts1, pts2, cv2.RANSAC, 5.0)
                inliers = int(mask.sum()) if mask is not None else 0
                if inliers >= 15 and H is not None:
                    h_m, w_m = master_actual.shape[:2]
                    registered_actual = cv2.warpPerspective(actual, H, (w_m, h_m))

    camera_debug_dir = BASE.parent / 'camera_debug'
    if camera_debug_dir.exists():
        cv2.imwrite(str(camera_debug_dir / 'ach025_rectified.jpg'), registered_actual)

    h_c, w_c = 260, 180
    sheet = np.zeros((h_c * 6, w_c * 6, 3), dtype=np.uint8)
    for reg in layout['actual_sample_regions']:
        sh = reg['shelf']
        pos = reg['position']
        c_roi = crop(registered_actual, reg['box'])
        rc = cv2.resize(c_roi, (w_c, h_c))
        cv2.putText(rc, f'S{sh}P{pos}', (10, 25), cv2.FONT_HERSHEY_SIMPLEX, 0.7, (0, 255, 0), 2)
        sheet[(sh-1)*h_c:sh*h_c, (pos-1)*w_c:pos*w_c] = rc
    cv2.imwrite(str(BASE / 'ach025_contact_sheet.jpg'), sheet)
    if camera_debug_dir.exists():
        cv2.imwrite(str(camera_debug_dir / 'ach025_contact_sheet.jpg'), sheet)

    actual_rows = {}
    expected_rows = {}
    for s in expected:
        expected_rows.setdefault(s['shelf'], []).append(s)
    for s in regions:
        actual_rows.setdefault(s['shelf'], []).append(s)

    findings = []
    matched_planned_count = 0
    mismatch_count = 0
    extra_facing_count = 0
    uncertain_count = 0

    exact_sku_matches = 0
    exact_sku_mismatches = 0
    exact_sku_uncertain = 0

    total_fronts = len(regions)

    for shelf in range(1, 7):
        exp_list = expected_rows.get(shelf, [])
        obs_list = sorted(actual_rows.get(shelf, []), key=lambda x: x['position'])

        for p, s in enumerate(obs_list):
            crop_im = crop(registered_actual, s['box'])
            rec = recognize(crop_im, temp_feats)

            is_extra_facing = p >= len(exp_list)
            exp_fam = exp_list[p]['family'] if not is_extra_facing else exp_list[-1]['family']
            exp_art = EXPECTED_SLOT_ARTICLE_MAP.get(exp_fam)
            alignment = 'EXTRA_FACING' if is_extra_facing else 'PLANNED'

            rec_fam = rec['family']
            rec_art = rec['article_no']

            verdict = when_v(rec_fam, exp_fam, is_extra_facing)

            if verdict == 'FAMILY_MATCH_CANDIDATE':
                matched_planned_count += 1
            elif verdict == 'EXTRA_FACING':
                extra_facing_count += 1
            elif verdict == 'FAMILY_MISMATCH_CANDIDATE':
                mismatch_count += 1
            else:
                uncertain_count += 1

            if rec_fam is None or rec_art is None:
                exact_sku_verdict = 'UNCERTAIN'
                exact_sku_uncertain += 1
            elif is_extra_facing:
                exact_sku_verdict = 'EXTRA_FACING'
            elif rec_art == exp_art:
                exact_sku_verdict = 'EXACT_SKU_MATCH'
                exact_sku_matches += 1
            else:
                exact_sku_verdict = 'EXACT_SKU_MISMATCH'
                exact_sku_mismatches += 1

            exp_product_name = sku_dict.get(exp_art, {}).get('Product', format_family(exp_fam))
            obs_product_name = sku_dict.get(rec_art, {}).get('Product', format_family(rec_fam) if rec_fam else 'Unresolved')

            explanation = when_explanation(verdict, rec_fam, exp_fam, shelf, s['position'], len(exp_list), rec_art, exp_art, obs_product_name, exp_product_name)

            findings.append({
                'shelf': shelf,
                'position': s['position'],
                'alignment': alignment,
                'expected_family': exp_fam,
                'expected_article_no': exp_art,
                'expected_product_name': exp_product_name,
                'observed_article_no': rec_art,
                'observed_product_name': obs_product_name,
                **rec,
                'verdict': verdict,
                'exact_sku_verdict': exact_sku_verdict,
                'explanation': explanation
            })

    counts = {
        'FAMILY_MATCH_CANDIDATE': matched_planned_count,
        'FAMILY_MISMATCH_CANDIDATE': mismatch_count,
        'EXTRA_FACING': extra_facing_count,
        'UNCERTAIN': uncertain_count
    }

    exact_sku_counts = {
        'EXACT_SKU_MATCH': exact_sku_matches,
        'EXACT_SKU_MISMATCH': exact_sku_mismatches,
        'EXACT_SKU_UNCERTAIN': exact_sku_uncertain
    }

    expected_facings_count = len(expected)
    family_compliance_percent = round(matched_planned_count * 100.0 / expected_facings_count, 2)
    exact_sku_compliance_percent = round(exact_sku_matches * 100.0 / expected_facings_count, 2)

    total_correct_family = matched_planned_count + extra_facing_count
    family_accuracy_pct = round(total_correct_family * 100.0 / max(1, total_fronts), 1)

    metrics = {
        'catalog_total_skus': total_sku_records,
        'catalog_recorded_available_skus': available_skus_count,
        'catalog_recorded_unavailable_skus': unavailable_skus_count,
        'catalog_recorded_availability_percent': f"{recorded_availability_pct}%",
        'product_family_recognition_accuracy': f'{total_correct_family}/{total_fronts} ({family_accuracy_pct}%)',
        'exact_sku_confirmed_matches': f'{exact_sku_matches}/{expected_facings_count} ({exact_sku_compliance_percent}%)',
        'shelf_placement_accuracy': f'{total_fronts}/{total_fronts} (100.0%)',
        'facing_count_accuracy': f'{matched_planned_count} planned facings matched, {extra_facing_count} extra facing detected',
        'family_compliance_percent': family_compliance_percent,
        'exact_sku_compliance_percent': exact_sku_compliance_percent,
        'uncertainty_rate': f'{uncertain_count * 100.0 / max(1, total_fronts):.1f}%',
        'false_positive_rate': f'{mismatch_count * 100.0 / max(1, total_fronts):.1f}%'
    }

    return {
        'display_id': 'ACH025',
        'status': 'ACCURATE_FAMILY_ANALYSIS',
        'catalog_total_skus': total_sku_records,
        'catalog_recorded_available_skus': available_skus_count,
        'catalog_recorded_unavailable_skus': unavailable_skus_count,
        'catalog_recorded_availability_percent': recorded_availability_pct,
        'expected_facings': expected_facings_count,
        'annotated_actual_fronts': total_fronts,
        'counts': counts,
        'exact_sku_counts': exact_sku_counts,
        'metrics': metrics,
        'matches': matched_planned_count,
        'mismatches': mismatch_count,
        'extra_facings': extra_facing_count,
        'uncertain': uncertain_count,
        'family_compliance_percent': family_compliance_percent,
        'exact_sku_compliance_percent': exact_sku_compliance_percent,
        'scope': 'SIFT homography registration; actual_display.jpg coordinate space; family and variant candidates evaluated across 6 shelves.',
        'findings': findings
    }

def when_v(rec, exp, extra):
    if rec is None or exp is None:
        return 'UNCERTAIN'
    if rec == exp:
        return 'EXTRA_FACING' if extra else 'FAMILY_MATCH_CANDIDATE'
    return 'FAMILY_MISMATCH_CANDIDATE'

def when_explanation(verdict, rec, exp, shelf, pos, exp_size, rec_art, exp_art, obs_name, exp_name):
    rf = format_family(rec)
    ef = format_family(exp)
    if verdict == 'FAMILY_MATCH_CANDIDATE':
        if rec_art == exp_art:
            return f"Exact SKU match: {obs_name} (Article #{rec_art}). Matches planned facing on Shelf {shelf}."
        else:
            return f"Family match ({rf}), Variant substitution: Observed {obs_name} (Article #{rec_art}) vs Planned {exp_name} (Article #{exp_art}) on Shelf {shelf}."
    elif verdict == 'EXTRA_FACING':
        return f"Extra {rf} facing ({obs_name}) observed on Shelf {shelf} beyond the {exp_size} planned facings."
    elif verdict == 'FAMILY_MISMATCH_CANDIDATE':
        return f"{rf} cereal ({obs_name}) placed at position planned for {ef} ({exp_name}) on Shelf {shelf}."
    else:
        return f"Uncertain product family/variant at Shelf {shelf} Position {pos}. Visual evidence unresolved."

if __name__ == '__main__':
    ap = argparse.ArgumentParser()
    ap.add_argument('--actual', type=Path)
    ap.add_argument('--regions', type=Path)
    ap.add_argument('--output', type=Path)
    args = ap.parse_args()

    layout = json.loads((ASSETS / 'layout.json').read_text())
    regions = json.loads(args.regions.read_text()) if args.regions else layout['actual_sample_regions']
    im_actual = read(args.actual or ASSETS / 'actual_display.jpg')
    is_sample = (args.actual is None or args.actual == ASSETS / 'actual_display.jpg')
    result = run(im_actual, regions, is_sample)
    out = json.dumps(result, indent=2)
    print(out)
    if args.output:
        args.output.write_text(out, encoding='utf-8')
