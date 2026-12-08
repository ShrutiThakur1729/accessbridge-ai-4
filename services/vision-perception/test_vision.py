import base64
from io import BytesIO
import pytest
from PIL import Image
from app.services.vision_service import decode_base64_image, _box_from_xyxy, _merge_detections, _rank_query_match

@pytest.mark.parametrize('size',[(320,640),(1080,1920),(1920,1080)])
def test_coordinate_normalization_across_sizes(size):
    w,h=size
    bounds=_box_from_xyxy(w/4,h/4,w*3/4,h*3/4,w,h)
    assert bounds.nx1==.25 and bounds.ny1==.25
    assert bounds.nx2==.75 and bounds.ny2==.75

def test_image_decode_and_rejection():
    stream=BytesIO(); Image.new('RGB',(100,200)).save(stream,format='PNG')
    image=decode_base64_image(base64.b64encode(stream.getvalue()).decode())
    assert image.shape[:2]==(200,100)
    with pytest.raises(ValueError): decode_base64_image('not valid @base64')
    with pytest.raises(ValueError): decode_base64_image(base64.b64encode(b'not an image').decode())
    with pytest.raises(ValueError): decode_base64_image('A'*(12*1024*1024+1))

def test_dimension_bomb_rejected_before_cv_decode():
    stream=BytesIO(); Image.new('1',(5000,5000)).save(stream,format='PNG')
    with pytest.raises(ValueError): decode_base64_image(base64.b64encode(stream.getvalue()).decode())

def test_geometry_cannot_inflate_text_confidence_or_move_target():
    text = dict(xyxy=(10,10,90,90),confidence=.4,ocr_text='Pay',label='Pay',source='ocr')
    geometry = dict(xyxy=(0,0,100,100),confidence=.99,label='button',source='yolo')
    for groups in ([[text],[geometry]], [[geometry],[text]]):
        result = _merge_detections(groups)
        assert len(result)==1
        assert result[0]['confidence']==.4
        assert result[0]['xyxy']==text['xyxy']
        assert _rank_query_match(result,'Pay') is None

def test_multilingual_targets_are_exact_and_unique():
    text = dict(xyxy=(10,10,90,90),confidence=.99,ocr_text='दवा',label='दवा',source='ocr')
    assert _rank_query_match([text],'दवा')=='vis_1'
    assert _rank_query_match([text],'द') is None
    ambiguous = _merge_detections([[text,dict(text)]])
    assert len(ambiguous)==2
    assert _rank_query_match(ambiguous,'दवा') is None
