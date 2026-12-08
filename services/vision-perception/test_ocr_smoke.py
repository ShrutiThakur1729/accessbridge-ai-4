"""Opt-in real OCR check; requires installed EasyOCR and model download access."""
import os
import pytest


@pytest.mark.skipif(os.getenv('ACCESSBRIDGE_RUN_OCR') != '1', reason='Opt-in real OCR model inference')
def test_real_ocr_button_and_confidence_gate():
    import numpy as np
    from PIL import Image, ImageDraw, ImageFont
    from app.services.vision_service import _detect_ocr, _rank_query_match
    font_path = os.environ['ACCESSBRIDGE_OCR_TEST_FONT']
    image = Image.new('RGB', (640, 240), 'white')
    ImageDraw.Draw(image).text((60, 70), 'Continue', fill='black', font=ImageFont.truetype(font_path, 64))
    detections = _detect_ocr(np.array(image)[:, :, ::-1].copy())
    matches = [item for item in detections if item['ocr_text'].casefold() == 'continue']
    assert matches, detections
    # Recognition and permission to tap are separate outcomes. A real model may
    # read the right text at low confidence; that result must remain non-actionable.
    actionable = [item for item in matches if item['confidence'] >= .8]
    selected = _rank_query_match(detections, 'Continue')
    assert (selected is not None) == (len(actionable) == 1)
    if selected is not None:
        index = int(selected.removeprefix('vis_')) - 1
        assert detections[index] in actionable
