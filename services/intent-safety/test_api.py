from fastapi.testclient import TestClient
from app.main import app

def test_internal_auth_and_healthcare_clarification(monkeypatch):
    monkeypatch.setenv('INTERNAL_API_KEY','test-only')
    client=TestClient(app)
    body={'user_id':'11111111-1111-4111-8111-111111111111',
          'task_id':'22222222-2222-4222-8222-222222222222','user_prompt':'remind me to take medicine'}
    assert client.post('/api/v1/plan',json=body).status_code==401
    result=client.post('/api/v1/plan',headers={'X-Internal-Key':'test-only'},json=body)
    assert result.status_code==200
    data=result.json()
    assert data['error']=='CLARIFICATION_REQUIRED' and data['steps']==[] and not data['is_completed']
    assert data['healthcare_task']['owner_id']==body['user_id']
