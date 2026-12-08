import pytest
from pydantic import ValidationError
from app.schemas.request import PlannerRequest
from app.schemas.healthcare import HealthcareTask, HealthcareStep
from app.services.healthcare_planner import healthcare_task
from app.services.vision_match import verified_visual_target
from app.services.planner_service import PlannerService
from app.schemas.action_plan import ActionPlanResponse,PlanStep,ActionType,RiskLevel

def request(text):
    return PlannerRequest(user_id='11111111-1111-4111-8111-111111111111',task_id='22222222-2222-4222-8222-222222222222',user_prompt=text,spoken_language='hi',session_language='mr')

def test_medication_entities_are_exact_and_sensitive():
    task=healthcare_task(request('Remind me to take "Paracetamol" 2.5 mg at 08:30 daily'))
    assert task.parameters['medicine']=='Paracetamol'
    assert task.parameters['dose']=='2.5 mg'
    assert task.original_transcript==task.normalized_transcript
    assert task.risk=='RED' and task.requires_confirmation and not task.missing_fields
    assert task.detected_language is None and task.response_language=='mr'

def test_missing_dose_never_invented():
    task=healthcare_task(request('remind me to take medicine'))
    assert 'dose' in task.missing_fields and 'time' in task.missing_fields
    assert 'dose' not in task.parameters

@pytest.mark.parametrize('text,intent',[('दवा खोजें','FIND_MEDICATION'),('औषध आठवण','SET_MEDICATION_REMINDER'),('find doctor','FIND_DOCTOR'),('open lab report','ACCESS_LAB_REPORT')])
def test_multilingual_intent(text,intent):
    assert healthcare_task(request(text)).intent.value==intent

def test_fabricated_entities_and_dependency_cycles_rejected():
    task=healthcare_task(request('find medicine "A"'))
    data=task.model_dump(); data['entities']={'medicine':'invented'}
    with pytest.raises(ValidationError): HealthcareTask(**data)
    data=task.model_dump(); data['steps']=[HealthcareStep(id=1,action='a',depends_on=[2])]
    with pytest.raises(ValidationError): HealthcareTask(**data)
    data=task.model_dump(); data['status']='completed'
    with pytest.raises(ValidationError): HealthcareTask(**data)

def node(text='Search',confidence=.9,x=.5):
    return dict(text=text,confidence=confidence,tap_x=x,tap_y=.4)

def test_vision_requires_unique_confident_target():
    assert verified_visual_target('Search',[node()])
    assert verified_visual_target('Search',[node(),node()]) is None
    assert verified_visual_target('Search',[node(confidence=.3)]) is None
    assert verified_visual_target('Search',[node(x=float('nan'))]) is None
    assert verified_visual_target('Search',[node(text='Buy')]) is None
    assert verified_visual_target('',[node()]) is None
    assert verified_visual_target('Search',[dict(node(),is_clickable=False)]) is None

def test_ambiguous_dose_requires_clarification_and_meridiem_preserved():
    task=healthcare_task(request('remind me to take "A" 5 mg or 10 mg at 08:30 pm'))
    assert 'dose' in task.missing_fields and 'dose' not in task.parameters
    assert task.parameters['time']=='08:30 pm'

@pytest.mark.parametrize('names',['"A" or "B"', 'A or B', 'A and B', '“A” किंवा “B”'])
def test_multiple_medicines_require_clarification(names):
    task=healthcare_task(request(f'remind me to take {names} 5 mg at 08:30'))
    assert 'medicine' in task.missing_fields
    assert 'medicine' not in task.parameters

def test_invalid_calendar_date_is_not_extracted():
    task=healthcare_task(request('book "Doctor A" 2026-02-31 at 10:30'))
    assert 'date' in task.missing_fields

def test_parameters_cannot_bypass_source_evidence():
    task=healthcare_task(request('find medicine "A"'))
    data=task.model_dump(); data['parameters']={'medicine':'invented'}
    with pytest.raises(ValidationError): HealthcareTask(**data)

def test_llm_coordinates_cannot_bypass_visual_evidence():
    plan=ActionPlanResponse(plan_id='p',user_goal='search',risk_level=RiskLevel.GREEN,total_steps=1,
       steps=[PlanStep(step_id=1,action=ActionType.CLICK,target_text='Search',tap_x=.2,tap_y=.3)])
    PlannerService._attach_vision_coordinates(plan,[])
    assert plan.steps[0].tap_x is None and plan.steps[0].execution_mode=='ACCESSIBILITY'
