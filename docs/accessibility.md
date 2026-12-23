# Accessibility

Goal: WCAG 2.2 level AA. Audited on 2026-12-23. This is a self-check, not a certificate, and **nobody has listened to MediQ with a
screen reader yet**.

## What was checked

* **Automatically:** axe-core 4.14 (WCAG 2.0 to 2.2, A and AA, plus best practices) in Chromium on 37 screens at 1280 and 320 pixels wide.
  The screens cover every page for visitors, patients, doctors, a doctor awaiting approval and admins, with open menus, dialogs and edit forms.
* **By script, keyboard only:** every control on 16 pages can be reached, is on screen and shows where focus is; dialogs and menus keep focus,
  close with Escape and give focus back.
* **By measurement:** no sideways scrolling at 320 pixels (tables scroll inside their own box); nothing cut off with wider text spacing;
  contrast of the texts on the green gradients, measured on the rendered pixels because axe cannot judge them.
* **By reading** the code and the accessibility tree of the booking pages.

## What was found and fixed

| Finding | Screens | Fix |
|---|---|---|
| No landmarks, no way to skip the menu | all | `header`, `nav`, `main`, `footer` and a "Skip to content" link |
| Every page had the same title; focus was lost when the page changed | all | `PageTitle` sets title and `h1`; `RouteFocus` moves focus to it |
| No main heading (17 screens) or two (home) | 20 | One `h1` per page |
| Menu lists built from invalid HTML | 37 | Real lists of links |
| Account menu opened on hover or focus only and could not be closed by keyboard; the phone menu let focus out behind it | all | Button with `aria-expanded`; focus trap; Escape |
| Text contrast too low: days without free times (2.3:1), times of notifications (2.3:1), status labels (4.4:1), texts on gradients | 12 | At least 4.5:1 |
| Borders of input fields hard to see (1.5:1), focus only a thin colour change | all forms | 3.6:1 borders, one clear focus ring everywhere |
| Fields without a label | doctor profile, doctor filter | Labels |
| Errors appeared for 3.5 seconds, away from the form | all forms | Errors stay until closed. Login, registration and profiles show them at the field and move focus there |
| Buttons such as "Cancel" sounded the same in each row | lists and tables | `aria-describedby` with the name in that row |
| Days without free times differed only in colour | booking | "no free times" or the number is read out |
| Focus lost after cancelling or marking as read | 3 | Focus moves to the list or the item |
| Login wider than a phone screen; system page too | 2 | Layout fixed |
| Movement could not be switched off | all | Respects the "reduce motion" setting |

axe reports no violations any more on any of these screens. `accessibility.test.tsx` repeats the automatic check for 22 pages on every pull
request (without contrast and width, because the test browser has no layout).

## Known gaps

* Not tried with NVDA, VoiceOver or TalkBack, and not with users who need them.
* A login ends after 2 hours without a warning or a way to extend it (WCAG 2.2.1).
* Stripe's payment page is Stripe's responsibility and was not checked.
