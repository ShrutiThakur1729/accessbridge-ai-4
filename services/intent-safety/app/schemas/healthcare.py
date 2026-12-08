from enum import Enum
from typing import Literal
from uuid import UUID, uuid4
from pydantic import BaseModel, ConfigDict, Field, model_validator


class HealthcareIntent(str, Enum):
    SET_MEDICATION_REMINDER = 'SET_MEDICATION_REMINDER'
    FIND_MEDICATION = 'FIND_MEDICATION'
    UPLOAD_PRESCRIPTION = 'UPLOAD_PRESCRIPTION'
    REQUEST_REFILL = 'REQUEST_REFILL'
    FIND_DOCTOR = 'FIND_DOCTOR'
    BOOK_APPOINTMENT = 'BOOK_APPOINTMENT'
    ACCESS_LAB_REPORT = 'ACCESS_LAB_REPORT'
    OPEN_TELEHEALTH = 'OPEN_TELEHEALTH'
    VIEW_MEDICATION_INFORMATION = 'VIEW_MEDICATION_INFORMATION'


class HealthcareStep(BaseModel):
    model_config = ConfigDict(extra='forbid')
    id: int = Field(gt=0)
    action: str
    depends_on: list[int] = Field(default_factory=list)
    status: Literal['pending','executing','verified','failed','cancelled'] = 'pending'


class HealthcareTask(BaseModel):
    model_config = ConfigDict(extra='forbid')
    id: UUID = Field(default_factory=uuid4)
    owner_id: UUID
    session_id: UUID
    original_transcript: str
    normalized_transcript: str
    spoken_language: str
    detected_language: str | None = None
    response_language: str
    intent: HealthcareIntent
    entities: dict[str,str] = Field(default_factory=dict)
    parameters: dict[str,str] = Field(default_factory=dict)
    steps: list[HealthcareStep] = Field(default_factory=list)
    risk: Literal['GREEN','YELLOW','RED']
    requires_confirmation: bool
    status: Literal['draft','awaiting_confirmation','executing','completed','failed','cancelled'] = 'draft'
    missing_fields: list[str] = Field(default_factory=list)

    @model_validator(mode='after')
    def validate_evidence_and_dependencies(self):
        seen = set()
        for step in self.steps:
            if step.id in seen or any(d not in seen for d in step.depends_on):
                raise ValueError('Invalid or cyclic step dependencies')
            seen.add(step.id)
        if any(value not in self.original_transcript for value in self.entities.values()):
            raise ValueError('Entity has no transcript evidence')
        if self.parameters != self.entities:
            raise ValueError('Parameters must preserve source-backed entities exactly')
        if self.risk == 'RED' and not self.requires_confirmation:
            raise ValueError('Sensitive task requires confirmation')
        if self.status == 'completed' and (not self.steps or any(s.status != 'verified' for s in self.steps)):
            raise ValueError('Completion requires verified steps')
        return self
