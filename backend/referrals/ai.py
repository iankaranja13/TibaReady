"""Claude-backed structuring of free-text referral notes.

The model may only reorganise what the clinician wrote. It must not invent facts, diagnose, or recommend
treatment. Output is a draft that a clinician confirms; missing fields are reported, never blocking.
"""
import json

from django.conf import settings

SYSTEM_PROMPT = """You help structure maternal emergency referral notes written by health workers in Kenya.

Rules:
- Use ONLY information stated in the notes. Never add, infer, or guess clinical facts, vital signs, doses, or history.
- Do not diagnose, recommend treatment, or assess urgency.
- Put each stated fact in the best-fitting section: situation (what is happening now and why the referral is needed),
  background (relevant history), observations (recorded measurements and findings). Use an empty string for a section with no information.
- List in missing_fields the items a receiving facility would normally need that the notes do not state
  (for example: blood pressure, pulse, gestation, estimated blood loss, interventions given, time of onset).
- bilingual_summary: a brief factual summary of the same content in English (en) and Kiswahili (sw). Add nothing new.
- The notes may be in English, Kiswahili, or mixed."""

SCHEMA = {
    "type": "object",
    "properties": {
        "ai_structured_notes": {
            "type": "object",
            "properties": {
                "situation": {"type": "string"},
                "background": {"type": "string"},
                "observations": {"type": "string"},
            },
            "required": ["situation", "background", "observations"],
            "additionalProperties": False,
        },
        "missing_fields": {"type": "array", "items": {"type": "string"}},
        "bilingual_summary": {
            "type": "object",
            "properties": {"en": {"type": "string"}, "sw": {"type": "string"}},
            "required": ["en", "sw"],
            "additionalProperties": False,
        },
    },
    "required": ["ai_structured_notes", "missing_fields", "bilingual_summary"],
    "additionalProperties": False,
}


class AIUnavailable(Exception):
    """Raised when AI structuring cannot run (no key, refusal, API failure). Referrals never depend on it."""


def get_client():
    import anthropic

    if not settings.ANTHROPIC_API_KEY:
        raise AIUnavailable("AI note structuring is not configured: ANTHROPIC_API_KEY is not set.")
    return anthropic.Anthropic(api_key=settings.ANTHROPIC_API_KEY)


def structure_notes(raw_notes, language="en", client=None):
    import anthropic

    client = client or get_client()
    try:
        response = client.beta.messages.create(
            model=settings.ANTHROPIC_MODEL,
            max_tokens=4096,
            betas=["server-side-fallback-2026-07-01"],
            fallbacks="default",
            output_config={"effort": "low", "format": {"type": "json_schema", "schema": SCHEMA}},
            system=SYSTEM_PROMPT,
            messages=[{"role": "user", "content":
                       f"Preferred language of the clinician: {language}.\n\n<notes>\n{raw_notes}\n</notes>"}],
        )
    except anthropic.APIConnectionError as e:
        raise AIUnavailable("Could not reach the AI service.") from e
    except anthropic.APIStatusError as e:
        raise AIUnavailable(f"AI service error ({e.status_code}).") from e
    except anthropic.AnthropicError as e:  # any other SDK failure: never surface as a 500
        raise AIUnavailable("The AI service is unavailable.") from e

    if response.stop_reason == "refusal":
        raise AIUnavailable("The AI service declined to process these notes.")
    text = next((b.text for b in response.content if b.type == "text"), None)
    if not text:
        raise AIUnavailable("The AI service returned no content.")
    try:
        data = json.loads(text)
        return {
            "ai_structured_notes": {k: str(data["ai_structured_notes"][k]) for k in ("situation", "background", "observations")},
            "missing_fields": [str(x) for x in data["missing_fields"]],
            "bilingual_summary": {"en": str(data["bilingual_summary"]["en"]), "sw": str(data["bilingual_summary"]["sw"])},
        }
    except (ValueError, KeyError, TypeError) as e:
        raise AIUnavailable("The AI service returned an unreadable response.") from e
