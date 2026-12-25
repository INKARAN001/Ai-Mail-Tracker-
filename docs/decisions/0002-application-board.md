# Decision 0002: How emails become cards on the application board

**Status:** decided, 25 Dec 2026
**Decision:** The AI only reads each email: company, role, stage and deadlines. Plain code then
decides which card the email belongs to and whether the card moves, using fixed rules that
tests check.

## In plain words

The board has one card for each company you applied to. Every sorted email about an
application either starts a card or joins one, and it may move the card to another column.
The AI is good at reading one email, but it can't see your other emails, so it never chooses
the card. Code does that, trying these in order:

1. **Same Gmail conversation.** A reply in a conversation that is already on a card joins
   that card, unless it is clearly about another company (the names don't even start the
   same way).
2. **Same company name.** Names are compared after tidying them up. Capitals, accents, "&",
   punctuation, a leading "The" and endings such as Ltd, Pvt or Inc are ignored, so
   "The Acme Software (Pvt) Ltd" and "ACME Software" are the same card.
3. **Same company email domain**, if the names also start with the same word. Domains that
   many companies share are never used: free email (gmail.com), job boards (linkedin.com,
   topjobs.lk), applicant tracking and test sites (greenhouse.io, hackerrank.com) and
   meeting tools. Prefixes such as careers. or mail. are dropped, so careers.acme.com counts
   as acme.com. Because the names must agree too, a recruitment agency writing about several
   companies from one address still gets one card per company.

If nothing matches, the email starts a new card.

## How a card moves

- **Forward only:** Applied → Assessment → Interview → Offer. A reminder about the test that
  arrives after the interview invite doesn't move the card back.
- **Rejected always applies**, from any column.
- **A rejected card reopens only on clear progress:** a later assessment, interview or offer,
  for example for another role at the same company.
- **Older emails never move a card.** Sorting goes newest first, so the inbox fills quickly,
  but the board reads emails oldest first, once each. An email that turns up late still
  joins the card's history, but it doesn't change the column.
- **Bounces:** if an application email bounces, the card is named after the domain that
  couldn't be reached (taken from the bounce's delivery report) and goes to Not delivered.
  A bounce never undoes progress on a card that has already moved.
- **Withdrawn is final for emails:** once a card is Withdrawn, emails no longer move it.

You can move any card by hand, and add cards for applications that never sent an email.
Every move goes into the card's history, with the email that caused it, or "by you".

## Deadlines on a card

The AI reads dates (tests, interviews, forms) from each email. Plain code then decides
whether a date is new, the same one again, or a moved one. The rule of thumb: **a missed
deadline is worse than a repeated reminder**, so when in doubt the app keeps both dates.

- **The same date again** (same kind, within 5 minutes), say in a reminder email, isn't
  saved twice.
- **A moved date**: a reply in the same Gmail conversation gives a new time for a test or
  interview that hadn't happened yet. The existing deadline moves. Only a newer email can
  move it, so an old email found late never moves it back.
- **Separate deadlines** are kept side by side:
  - two dates in one email ("CV by Monday, transcript by Friday");
  - a date from a new conversation, such as a second interview;
  - a new date after the earlier one has passed, a new round.

The cost of being careful: a reschedule sent as a brand-new email, rather than a reply,
shows both dates. You can mark the old one Done.

## Known limits

- **One card per company.** Two roles at the same company share a card. Splitting cards by
  role can come later if it's needed.
- **No merging yet.** A company that shows up under two very different names (for example a
  brand name and a legal name) makes two cards.

## Where it lives

`StageRules` and `ApplicationTracker` in the worker, and `CompanyNames` in `backend/common`.
Each has tests: `StageRulesTest`, `ApplicationTrackerIT` and `CompanyNamesTest`.

## Alternative considered

**Let the AI choose the card.** We could send the AI the list of existing cards with every
email and ask which one it belongs to. We didn't, for two reasons. Each email would cost more
as the list grows. And a wrong match would be hard to notice and hard to test. With matching
in code, the rules are the same every time and each one has a test.
