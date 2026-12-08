import math
import unicodedata

def verified_visual_target(target, nodes):
    """Only unique, high-confidence, explicitly labelled matches are actionable."""
    normalize = lambda text: unicodedata.normalize('NFKC',str(text or '')).strip().casefold()
    wanted = normalize(target)
    if not wanted:
        return None
    matches = []
    for node in nodes:
        if not isinstance(node, dict) or node.get('is_clickable') is False:
            continue
        try:
            x,y,confidence = float(node['tap_x']),float(node['tap_y']),float(node.get('confidence',0))
        except (KeyError,ValueError,TypeError):
            continue
        if not all(math.isfinite(v) for v in (x,y,confidence)) or not 0 <= x <= 1 or not 0 <= y <= 1 or confidence < .8:
            continue
        if any(normalize(node.get(field)) == wanted for field in ('text','ocr_text','content_description')):
            matches.append(node)
    return matches[0] if len(matches) == 1 else None
