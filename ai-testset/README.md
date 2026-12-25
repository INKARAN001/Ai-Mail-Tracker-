# AI test set

Hand-labelled emails used to measure the classifier (plan targets: 90% category,
85% priority within one point, 95% company match). Week 1 goal: 50 emails; week 8: 200.

**Real emails are personal data.** Put exported emails in `ai-testset/data/`, which is
git-ignored. Only `labels.template.csv` and this README are committed.

## Labels

One row per email in `data/labels.csv`, using the columns from `labels.template.csv`:

| Column | Values |
|---|---|
| `gmail_message_id` | Gmail's message id |
| `category` | APPLICATION, JOB_ALERT, PERSON, NOTIFICATION, ORDER, CODE_SECURITY, PROMOTION, BOUNCE, OTHER |
| `priority` | 1 (noise) to 5 (act today), see the priority guide in the plan |
| `needs_action` | true / false |
| `company` | company the email is about, blank if none |
| `stage` | APPLIED, ASSESSMENT, INTERVIEW, OFFER, REJECTED, NOT_DELIVERED, blank if none |
| `notes` | why, for the hard cases |

BOUNCE is listed as its own category here: the plan's fixed rules detect bounces, but its
category list has no slot for them.

## Measuring accuracy

The worker has a check mode that sorts every labelled email and compares the answers
with your labels. It fetches each email from Gmail and sorts it exactly as the worker
does: fixed rules first, then the AI. Nothing is saved to the database, and the
scheduled sync doesn't run while the check runs.

You need:
- `ANTHROPIC_API_KEY` in `.env`. 50 emails with Claude Haiku 5.5 cost well under one US cent.
- The Gmail account the labels came from, connected by signing in to the app locally.
  If several accounts are connected, also set `EVAL_ACCOUNT` to that address.

Load `.env` into your shell, then from the repository root:

```sh
cd backend
EVAL_LABELS="$(pwd)/../ai-testset/data/labels.csv" mvn -pl worker -am spring-boot:run
```

It prints a score for each field next to the plan's targets, and lists the emails with
a mistake by Gmail message id only:

```
AI accuracy on 50 labelled emails (model claude-haiku-5-5)

  Category                  46/50   92%   meets 90%
  Priority within 1         44/50   88%   meets 85%
  Priority exact            ...
  Needs action              ...
  Company (applications)    19/20   95%   meets 95%
  Stage (applications)      ...
```

(The numbers above only show the layout; they aren't real results.)

- **Company and stage** are scored only on emails labelled with a stage, the ones about
  an application. A company counts as right when the names match once "(Pvt) Ltd" and
  the like are dropped, or start with the same word ("3CS" and "3CS Technologies").
- An email the AI **couldn't sort** counts as wrong on every field. One that is **no
  longer in Gmail** is left out and reported separately.

Every email side by side, with its subject and the AI's summary, is written to
`ai-testset/data/accuracy-results.csv`. It's in the git-ignored folder because it
holds email content.
