# Decision 0001: AI model for sorting emails

**Status:** decided, 18 Dec 2026
**Decision:** Claude Haiku 5.5 (`claude-haiku-5-5`) through the Anthropic API, called from
the worker with the official Anthropic Java SDK.

## In plain words

Every new email that the simple rules can't sort goes to an AI model. The model sends back
its category, priority, a one-line reason, a short summary, the company and stage if it's a
job application, and any deadlines. We need a model that is cheap enough to run on every
email, fast enough to sort an email in seconds, and reliable at returning exactly that
structure.

## Why Claude Haiku 5.5

| Need | How Haiku 5.5 meets it |
|---|---|
| Cheap | $0.10 per million input tokens, $0.50 per million output tokens (list price, Dec 2026) |
| Exact JSON every time | Structured outputs (`output_config.format` with a JSON schema): the API guarantees a reply that matches our schema, so the Java code never has to fix broken JSON |
| Fast | Smallest current Claude model, built for high-volume work like this |
| Room to grow | 1M-token context, so the last 10 user corrections fit easily as examples in the prompt |

**Cost per student.** The plan estimates about 450 AI calls a month per user (30 emails a day,
half sorted by rules), about 500 input and 150 output tokens each:

- input: 450 × 500 = 225,000 tokens → about $0.02
- output: 450 × 150 = 67,500 tokens → about $0.03

That comes to **about 6 US cents per user per month**. Even with the 10 correction examples
added to every prompt, it stays around 10 cents. 50 pilot students would cost about $5 a
month. The plan's limit was "well under one dollar".

## Settings used

Built in `backend/worker/src/main/java/app/mailtracker/worker/ai/ClaudeEmailClassifier.java`.

- `model: "claude-haiku-5-5"`
- `output_config.effort: "low"`. Sorting an email is a simple task, and lower effort is
  faster and cheaper. Raise it only if the AI test set shows it helps.
- `output_config.format`: the JSON schema from the plan's "LLM output" section, with
  `category` restricted to our category list and `priority` to 1-5.
- `max_tokens` 2,048. The reply is short, but Haiku 5.5 thinks briefly before answering
  and that thinking counts toward the limit.
- Still validate every field in Java. Email text is untrusted, so the model's output is only data.
- Handle `stop_reason: "refusal"`: Haiku 5.5 has no automatic fallback to another model.
  Treat a refusal like any other failure: leave the email unsorted at priority 3 so a
  person still sees it, and never archive it.

## Before the pilot: check the data terms

Google's user-data policy requires that Gmail content sent to an AI provider is not used to
train models. Before the pilot and before Google verification:

1. Read Anthropic's current commercial terms and privacy center. Confirm that API data is
   not used for training, and note how long API inputs and outputs are kept.
2. If shorter retention is needed for Google's security assessment, ask Anthropic about
   zero data retention for the organization.
3. Write the answers into the privacy policy (what is sent to the AI and what is kept).

## Alternative considered

Gemini Flash-class models, which the plan also named. They would also work and keep
everything on Google Cloud. Haiku 5.5 was chosen for its guaranteed-schema JSON output and
very low price. The LLM call sits behind one Java interface in the worker, so switching
providers later means changing one class.
