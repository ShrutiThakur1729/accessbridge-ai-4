import base64
from fastapi.testclient import TestClient
from app.main import app


def test_vision_authentication_and_invalid_image(monkeypatch):
    monkeypatch.setenv('INTERNAL_API_KEY', 'test-only-internal-key')
    with TestClient(app) as client:
        assert client.get('/health').status_code == 200
        assert client.post('/api/v1/analyze', json={'image_base64':'AAAA'}).status_code == 401
        response = client.post('/api/v1/analyze', headers={'X-Internal-Key':'test-only-internal-key'},
                               json={'image_base64':base64.b64encode(b'not an image').decode()})
        assert response.status_code == 400
        assert 'supported image' in response.json()['detail']
