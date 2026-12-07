import pytest
from pydantic import ValidationError

from app.schemas.action_plan import ActionPlanResponse, PlanStep, ActionType, RiskLevel
from app.services.safety_service import SafetyService


def plan(target="Search"):
    return ActionPlanResponse(plan_id="test", user_goal="navigate", risk_level=RiskLevel.GREEN,
                              total_steps=1, steps=[PlanStep(step_id=1, action=ActionType.CLICK, target_node=target)])


def test_safe_navigation_passes():
    result, blocked = SafetyService.intercept_plan(plan(), "open pharmacy")
    assert not blocked
    assert result.steps[0].action == ActionType.CLICK


@pytest.mark.parametrize("target", ["Buy", "Confirm payment", "Delete account", "Grant permission"])
def test_planner_cannot_downgrade_sensitive_action(target):
    result, blocked = SafetyService.intercept_plan(plan(target), "continue")
    assert blocked
    assert result.error == "HARD_STOP"
    assert all(s.action == ActionType.HARD_STOP for s in result.steps)


def test_unknown_plan_fields_rejected():
    with pytest.raises(ValidationError):
        ActionPlanResponse(**(plan().model_dump() | {"bypass_safety": True}))


def test_safety_does_not_log_patient_prompt(caplog):
    SafetyService.build_hard_stop_plan("private patient detail", "financial")
    assert "private patient detail" not in caplog.text
