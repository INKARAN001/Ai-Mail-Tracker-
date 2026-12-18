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
