"""Conservative healthcare intent routing with source-backed entity extraction."""
import re
from datetime import date
from uuid import UUID, uuid4
from app.schemas.healthcare import HealthcareTask, HealthcareStep

PATTERNS = [
 ('SET_MEDICATION_REMINDER', r'\b(remind|reminder)\b|याद दिला|आठवण'),
 ('UPLOAD_PRESCRIPTION', r'\b(upload|prescription)\b|पर्चा|प्रिस्क्रिप्शन'),
 ('REQUEST_REFILL', r'\b(refill|reorder)\b|दोबारा.*दवा|पुन्हा.*औषध'),
 ('BOOK_APPOINTMENT', r'\b(book|appointment)\b|अपॉइंटमेंट|भेट ठरव'),
 ('ACCESS_LAB_REPORT', r'\b(lab report|test report|report)\b|रिपोर्ट|अहवाल'),
 ('OPEN_TELEHEALTH', r'\b(telehealth|teleconsult|video consultation)\b|ऑनलाइन.*डॉक्टर'),
 ('FIND_DOCTOR', r'\b(doctor|physician|specialist)\b|डॉक्टर'),
 ('VIEW_MEDICATION_INFORMATION', r'\b(side effects|medicine information)\b|दुष्परिणाम'),
 ('FIND_MEDICATION', r'\b(medicine|medication|pharmacy|tablet)\b|दवा|औषध'),
]
REQUIRED = {
 'SET_MEDICATION_REMINDER':['medicine','dose','time'], 'FIND_MEDICATION':['medicine'],
 'VIEW_MEDICATION_INFORMATION':['medicine'], 'REQUEST_REFILL':['medicine'],
 'BOOK_APPOINTMENT':['provider','date','time'], 'UPLOAD_PRESCRIPTION':['document'],
}
SENSITIVE = {'UPLOAD_PRESCRIPTION','REQUEST_REFILL','BOOK_APPOINTMENT','SET_MEDICATION_REMINDER'}


def healthcare_task(request) -> HealthcareTask | None:
    original = request.user_prompt or ''
    intent = next((name for name, pattern in PATTERNS if re.search(pattern, original, re.I)), None)
    if not intent:
        return None
    entities = {}
    # Quoted names are preserved byte-for-byte; uncertain names are clarified, never guessed.
    quoted = list(dict.fromkeys(re.findall(r'["“]([^"”]+)["”]', original)))
    if len(quoted) == 1:
        key = 'provider' if intent in {'BOOK_APPOINTMENT','FIND_DOCTOR'} else 'document' if intent == 'UPLOAD_PRESCRIPTION' else 'medicine'
        entities[key] = quoted[0]
    elif not quoted and intent in {'SET_MEDICATION_REMINDER','FIND_MEDICATION','REQUEST_REFILL','VIEW_MEDICATION_INFORMATION'}:
        named = re.search(r'(?:medicine|medication|tablet|take|दवा|औषध)\s+([^\d\n,;]+?)(?=\s+\d|\s+at\b|\s+every\b|\s+daily\b|[.!?]|$)', original, re.I)
        if named and not re.search(r'\b(?:or|and)\b|या|किंवा|आणि', named.group(1), re.I) and named.group(1).strip().lower() not in {'my','some','a','the','please','reminder','information'}:
            entities['medicine'] = named.group(1).strip()
    for key, pattern in [('dose',r'(?<![\d.])\d+(?:\.\d+)?\s*(?:mg|mcg|ml|g)\b'),
                         ('time',r'(?<![\d:])(?:[01]?\d|2[0-3]):[0-5]\d(?:\s*[ap]m)?\b'),
                         ('date',r'\b\d{4}-\d{2}-\d{2}\b'),
                         ('frequency',r'\b(?:daily|weekly|twice daily)\b|रोज|दररोज')]:
        values = list(dict.fromkeys(match.group(0) for match in re.finditer(pattern,original,re.I)))
        if len(values) != 1:
            continue  # Conflicting instructions need clarification, never pick the first.
        value = values[0]
        if key == 'date':
            try: date.fromisoformat(value)
            except ValueError: continue
        if key == 'time' and re.search('[ap]m$', value, re.I) and not 1 <= int(value.split(':')[0]) <= 12:
            continue
        entities[key] = value
    missing = [name for name in REQUIRED.get(intent,[]) if name not in entities]
    sensitive = intent in SENSITIVE
    return HealthcareTask(
        id=UUID(request.task_id) if request.task_id else uuid4(), owner_id=UUID(request.user_id),
        session_id=UUID(request.session_id or request.task_id) if request.session_id or request.task_id else uuid4(),
        original_transcript=original, normalized_transcript=original,
        spoken_language=request.spoken_language or request.session_language or 'en',
        detected_language=request.detected_language, response_language=request.session_language or 'en',
        intent=intent, entities=entities, parameters=entities.copy(), risk='RED' if sensitive else 'GREEN',
        requires_confirmation=sensitive, status='awaiting_confirmation' if sensitive or missing else 'draft', missing_fields=missing,
        steps=[HealthcareStep(id=1,action='review_details'),HealthcareStep(id=2,action=intent,depends_on=[1])])
