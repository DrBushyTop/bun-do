---
name: Bun Do
description: Native household task notebook
colors:
  light-primary: "#245B48"
  light-onPrimary: "#FFFFFF"
  light-primaryContainer: "#BCEBD2"
  light-onPrimaryContainer: "#082116"
  light-surface: "#F8F9F4"
  light-onSurface: "#191D19"
  light-surfaceContainerLow: "#F2F4EE"
  light-onSurfaceVariant: "#566056"
  light-outline: "#747D73"
  light-outlineVariant: "#DDE2D9"
  light-error: "#BA1A1A"
  light-onError: "#FFFFFF"
  dark-primary: "#A1D2BA"
  dark-onPrimary: "#083827"
  dark-primaryContainer: "#28513F"
  dark-onPrimaryContainer: "#D6F8E4"
  dark-surface: "#111511"
  dark-onSurface: "#E0E4DD"
  dark-surfaceContainerLow: "#191D18"
  dark-onSurfaceVariant: "#A9B3A7"
  dark-outline: "#8C958B"
  dark-outlineVariant: "#2F362F"
  dark-error: "#FFB4AB"
  dark-onError: "#690005"
typography:
  headlineLarge:
    fontFamily: sans-serif
    fontSize: "22sp"
    fontWeight: 500
    lineHeight: "28sp"
  headlineMedium:
    fontFamily: sans-serif
    fontSize: "22sp"
    fontWeight: 500
    lineHeight: "28sp"
  headlineSmall:
    fontFamily: sans-serif
    fontSize: "18sp"
    fontWeight: 500
    lineHeight: "24sp"
  titleLarge:
    fontFamily: sans-serif
    fontSize: "18sp"
    fontWeight: 500
    lineHeight: "24sp"
  titleMedium:
    fontFamily: sans-serif
    fontSize: "16sp"
    fontWeight: 500
    lineHeight: "22sp"
  bodyLarge:
    fontFamily: sans-serif
    fontSize: "14sp"
    fontWeight: 400
    lineHeight: "20sp"
  bodyMedium:
    fontFamily: sans-serif
    fontSize: "14sp"
    fontWeight: 400
    lineHeight: "20sp"
  bodySmall:
    fontFamily: sans-serif
    fontSize: "12sp"
    fontWeight: 400
    lineHeight: "16sp"
  labelLarge:
    fontFamily: sans-serif
    fontSize: "14sp"
    fontWeight: 500
    lineHeight: "20sp"
  labelMedium:
    fontFamily: sans-serif
    fontSize: "12sp"
    fontWeight: 500
    lineHeight: "16sp"
spacing:
  step-4: "4dp"
  step-8: "8dp"
  step-12: "12dp"
  step-16: "16dp"
  step-24: "24dp"
  step-32: "32dp"
components:
  primary-button:
    backgroundColor: "{colors.light-primary}"
    textColor: "{colors.light-onPrimary}"
    typography: "{typography.labelLarge}"
    rounded: "9dp"
  task-row:
    backgroundColor: "{colors.light-surface}"
    textColor: "{colors.light-onSurface}"
    typography: "{typography.bodyLarge}"
---
# Bun Do design direction

Status: on December 28, 2026 the owner picked the "Next step" direction and reopened every earlier UI choice. This file describes that direction. It replaces the September household study, the illustrated task screens and the light-only decision. A desktop view comes later.

## Idea

A reminder is easy to dismiss when it says only what, not why or how to start. Each task therefore carries three things next to its title: why it matters, the next step, and links to the work it belongs to. The top task shows them in full; the rest stay one compact row each.

Bun Do means "the way of the bun." The rabbit appears in the launcher, the list header, welcome and Together. Tasks themselves carry no illustration. Language is literal. No scores or rankings for members.

Use the approved refined salute in `assets/brand/bun-do-evergreen.svg`. The small upright rabbit faces right, with one outward-curved ear, a defined nose, a calm eye, joined forepaws, planted feet and a tied belt. The owner preferred this refined drawing over the compact variant and found it recognizable at 24 pixels. Preserve the same drawing, including nose, eye and knot, at every size. The SVG has a nominal 48-pixel size and a 1024-unit view box.

Use exact evergreen `#245B48` on light backgrounds and `assets/brand/bun-do-paper.svg`, `#F8F9F4`, on dark or evergreen backgrounds. Both files share one compound path with opaque fill and transparent cutouts. Do not add gradients, texture or translucent body shading. Keep the silhouette within the adaptive icon safe zone when creating Android launcher layers; browser crop previews are not device validation. No crown, copied comic linework, weapons, lettering inside the icon or bread imagery. The supplied King Bun reference informs the dignity and humor only. Rejected drafts and the compact variant have been removed.

## Tokens

Light and dark are both supported, and follow the phone unless the user chooses. Wallpaper colour is off. `src/BunDo.Android/app/src/main/java/fi/bundo/ui/Theme.kt` holds every role.

| Role | Light | Dark |
| --- | --- | --- |
| primary | `#245B48` | `#A1D2BA` |
| onPrimary | `#FFFFFF` | `#083827` |
| primaryContainer | `#BCEBD2` | `#28513F` |
| onPrimaryContainer | `#082116` | `#D6F8E4` |
| secondary | `#52635A` | `#B7CBC0` |
| onSecondary | `#FFFFFF` | `#23352C` |
| secondaryContainer | `#D5E8DC` | `#394B41` |
| onSecondaryContainer | `#102018` | `#D5E8DC` |
| surface / background | `#F8F9F4` | `#111511` |
| onSurface | `#191D19` | `#E0E4DD` |
| surfaceContainerLow | `#F2F4EE` | `#191D18` |
| surfaceContainer | `#ECEFE8` | `#1D211C` |
| surfaceContainerHigh | `#E6E9E2` | `#282C26` |
| onSurfaceVariant | `#566056` | `#A9B3A7` |
| outline | `#747D73` | `#8C958B` |
| outlineVariant | `#DDE2D9` | `#2F362F` |
| edge of a control (`controlEdge()`) | `#C9D1C6` | `#465248` |
| error / onError | `#BA1A1A` / `#FFFFFF` | `#FFB4AB` / `#690005` |
| errorContainer / onErrorContainer | `#FFDAD6` / `#410002` | `#93000A` / `#FFDAD6` |
| warningContainer / onWarningContainer | `#FFE9BF` / `#6B4400` | `#3D3114` / `#FFE2A9` |

The warning pair is for late tasks and tasks that were moved again and again. Red is for losing something and for recording.

Type is the phone's own sans, Roboto on most phones, in regular and medium. There are five sizes: 12, 14, 16, 18 and 22 sp. Nearly everything is 14: rows, buttons, fields and running text. 12 is for section labels, dates and hints, 16 for a card's or a new task's title, 18 for the title of a page, sheet or dialog, and 22 for the welcome. Before making a text larger, tell it apart by weight, then by colour, then by space. Never scale a role in code.

Icons are Lucide outlines, 16 to 20 dp, and no other family. Buttons are 40 dp high, a page's main actions 44 and choices 36, each with a 48 dp touch target; the seven weekdays may be narrower. Spacing steps are 4, 8, 12, 16, 24 and 32 dp. The gap inside a group is about half the gap between groups. Gutters are 16 dp on compact widths, 24 dp otherwise. Controls have 9 to 10 dp corners, cards 12 to 16 dp, sheets 20 dp. Nothing is a pill except the navigation indicator. Use hairline borders rather than shadows.

A view has one filled button and offers no action twice. Alternatives that belong together share one line and its whole width (`ChoiceRow`). The chosen one has a tonal fill and a 2 dp border in the primary colour. When large text does not fit, they continue in even columns, never with one left alone. Two actions side by side (`ActionPair`) are equal halves, or stack at full width.

A dialog (`BunDialog`) names what it does in its title and on its button, with Cancel at the left. An action that loses something is red there and where it was opened. A wait or a failure stays above the buttons while the rest scrolls. Menus use `MenuAction` for actions and `MenuChoice` for a choice, with a check mark on the current one. A page that does not fit in a dialog is a page.

`ui/Kit.kt` holds the shared parts: page header, buttons, fields, dialogs, menus, choices, empty states, badge, section heading, next-step line, connection note and link chip. Use these before Material's own; several take over Material's name on purpose. A field has its label above it. Every page below the list has the way back and its name on one line. Every heading inside a page is a `SectionLabel`.

## Tasks

- **List.** Grouped by Today, Next 7 days, No date and Later. Late, urgent and waiting reminders count as Today. The first task is a card with why, next step and actions; the others are flat rows with the next step below the title and the date at the right. A late task says how late it is, not also the date. Only late and repeatedly moved tasks are amber; Urgent is a quiet badge. A closed late row also says how often it was moved. A finished task stays ticked and struck through for a moment, and then the rows below move up. A row swiped to the right follows the finger over a tick, which turns green where letting go finishes the task.
- **Capture.** One line at the bottom, with voice beside it. A date typed in the title ("tomorrow 10", "huomenna klo 10") becomes the due date, is shown under the title and as the chosen due date, and can be kept as text instead. Only that date is then left alone, also when the draft is opened again; another one is read. The header says who will see the task. There is one Save, and Enter in the title does the same. The message after it says which group the task is in, and the list scrolls to it if it is out of sight. Steps are added on the task's own page.
- **Task.** Title, date and claim, why, next step, linked work, steps. A next step that is written is read; only an empty one opens the form. Move and Done stay at the bottom. Finishing a task, or saying it is not needed, goes back to the list, or from a step to its checklist. Where the list is beside the page, the page stays. Deleting a task that ends a repeat asks first, because restoring the task does not bring the repeat back. Edit is in the header, everything else in the menu, with what ends the task last and Delete in red. Who took it is shown as initials and a name.
- **When.** One sheet for due date, urgency, hiding until later and repeats. A choice takes effect at once. Moving a dated task to another day closes the sheet, once the choice has been seen, and can be undone. A move that is undone is not counted. A first day, a time, urgency and clearing the date leave the sheet open. Tomorrow and next week mean 9 in the morning when hiding. In a family the sheet says that hiding is for everyone, and that a task someone has taken becomes free. A reminder of a family's task therefore offers Move, not an hour's hiding. Only a repeat has Save, and the rest of the sheet waits while one is being edited.
- **Moved again.** A task shows how often it was put off from the second time. From the third, it asks whether it is still needed: break it into steps, or say that it is not. Another day is still one tap away under Move. The count is kept on the phone and is not shared.
- **Reminders.** One notification per task. Closed, it shows the next step, or the reason when there is none. Open, it shows the next step, the reason and, from the third move, how often the task was moved. A checklist without a next step of its own shows its first open step. Nothing fills the space when a task has only a title. It stays until the task is handled or the reminder is swiped away, also over a restart of the phone. Finishing one never hides another.

Why, next step and links are kept in the ordinary description, so older clients and other tools can read them: free text is why, a last line starting with `→ ` is the next step, and lines that are only a URL are links. See `data/TaskBrief.kt`.

## Other screens

Settings, account and Together use full-width rows with an optional icon, the current value below the label and a chevron. One row is one target. A page opened from Lists, Together or Activity leads back to the same place in it. Lists, Together and Activity show cached content while they refresh. Adventure and Bun's journey live in Together and keep their artwork; its provenance is in `assets/illustrations/ARTWORK.md`.

Voice records as soon as it opens: a ring that follows the voice, the time used of two minutes, and Cancel beside Stop and review. "Discard and type" deletes the recording even when recordings are kept. The review shows the same fields as a task, already filled in, and who will see it. Nothing is saved until Save. A revision by AI is shown as Current and Proposed before it is accepted, and never drops a date the user chose. Saved recordings are opt-in. After a failure the way to a kept recording is a button, not a sentence.

## Behaviour and quality

- The language is plain, short and easy to understand: no jargon, no repetition, no filler or slogans. A sentence that can go, goes.
- Finnish and English say the same thing. Finnish is the default. One word per thing: list (lista), family (perhe), hidden (piilotettu), move (siirrä).
- A failure is said once, where the action was started, and is gone when that place is left or the action is tried again.
- A lost connection is a quiet note with what is still shown, not an error in red. Red text is for something that was refused or lost.
- Times follow the language and the phone's 12 or 24 hour setting (`timeText`), and never show a raw ISO value.
- Text grows and wraps. Check font scale 1.0, 1.5 and 2.0. From 1.5 a 24-hour time is typed, because the two rings of the clock run together.
- Targets are 48 dp. Colour never carries a state alone.
- State changes take about 200 ms, and only one thing moves at a time: a tapped row grows, or rows slide to their new places. Reduced motion and the app's own switch turn optional motion off; the same states then show without moving.
- A page greys out only when an action takes longer than half a second.
- Say something only when the user can act on it. Undo is offered for finishing and hiding. A deleted task stays open with Restore.
- Reorder works by handle, by move buttons and by keyboard.
- Reading columns stop at 720 dp, forms at 640 dp. From 840 dp a task can sit beside the list.
