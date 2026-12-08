"""Opt-in real OCR check; requires installed EasyOCR and model download access."""
import os
import pytest


@pytest.mark.skipif(os.getenv('ACCESSBRIDGE_RUN_OCR') != '1', reason='Opt-in real OCR model inference')
def test_real_ocr_english_button():
    import numpy as np
    from PIL import Image, ImageDraw, ImageFont
    from app.services.vision_service import _detect_ocr
    font_path = os.environ['ACCESSBRIDGE_OCR_TEST_FONT']
    image = Image.new('RGB', (640, 240), 'white')
    ImageDraw.Draw(image).text((60, 70), 'Continue', fill='black', font=ImageFont.truetype(font_path, 64))
    detections = _detect_ocr(np.array(image)[:, :, ::-1].copy())
    assert any(item['ocr_text'].casefold() == 'continue' and item['confidence'] >= .8 for item in detections), detections
