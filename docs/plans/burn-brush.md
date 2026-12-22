# Faster burn marking: depth brush and whole-limb scope

Status: released in 0.7.2 (2026-12-21), after tests on a phone. The design was agreed with the user in
discussion; the answers are under "Decisions". All steps are done: the annotated
`06_card_burns_1` (brush bar) and `06_card_burns_2` (marked figures) screens were taken on the
phone.

## Goal

Mark large burns in a few taps instead of one dialog per region. Two cases set the bar:

| Case | Regions | Area (adult) | Taps today | Taps with the brush (starting on 2nd) |
|---|---|---|---|---|
| Whole right arm, partial thickness (2nd degree) | R upper arm, forearm, hand, front and back: 6 | 9.5% | 18 | 3 |
| Front of both arms, both legs and the chest, partial thickness | 6 arm + 6 leg + chest: 13 | 9.5 + 20 + 7 = 36.5% | 39 | 6 |
| Both of the above | 16 | 41.25% | 48 | 7 |
| Whole right arm partial thickness, hand full thickness (3rd degree) | 6 | PT 7 + FT 2.5 | 18 | 7 |

The sync format does not change, so 0.7.2 and 0.7.1 devices keep working together.

## What the code gives us today

- The injury box has two views, *All injuries* and *Burns* (`Ui.java`, the injury section
  of the card screen). Both diagrams, front and back, are drawn side by side by
  `BodyMapView`, so no flipping is needed.
- In the burn view a tap on a region opens `Ui.burnDialog`: buttons *Whole*, *1/2*, *1/4*,
  a percent field, a depth radio group (not recorded, superficial, partial, full) and
  *Save*. An empty percent saves the whole region. Depth starts at *not recorded* every
  time, so each region takes three taps: region, depth, *Save*.
- Regions come from `BodyMap.regions(view)`: head, neck, chest/upper back,
  abdomen/lower back, pelvis/buttocks, and per side `upper arm`, `forearm`, `hand`,
  `thigh`, `lower leg`, `foot`, with ` (back)` on the back view. `Region.centre()` gives a
  point inside each region.
- `Burns.regionMax` holds the adult Lund and Browder share of each region (arm 9.5 front
  and back, leg 20, chest 7). `Burns.find` keeps one burn per region.
- On the card, a burn is a `burn` entry keyed by `loc`. A new assessment of a region
  replaces those the screen showed (`Card.burn`, `over`); two in force are a conflict
  (`Card.burns`). The entries are written on save from the difference between the card
  before and after (`CardBridge`), so changing a region several times before saving
  writes one entry.
- `BodyMapView` reports taps only (`Listener.onTap`); it has no long press.

## Design

### Brush bar

In the burn view, on an editable card, a bar above the diagram holds:

- **Depth**: *2nd (PT)*, *3rd (FT)*, *1st (SF)*, *Not recorded*, *Erase*. One is selected
  at a time, or none; tapping the selected one clears it.
- **Scope**: *Region* and *Whole limb*.

When the pane opens, *2nd (PT)* and *Region* are selected, so the first tap on a region
already marks it. The selection is then kept while the pane is open, like `burnMode`.
With no depth selected a tap opens `burnDialog` as today, so the old way is one tap away.
While no burn is marked, the hint line says that a tap marks the region as 2nd degree.

### Severity

Depths are ordered: full thickness > partial thickness > superficial > not recorded. A
brush raises a region's depth and never lowers it. So the order of marking does not
matter: painting the whole arm 2nd degree after marking the hand 3rd keeps the hand 3rd.
A region marked with two depths takes the more severe one; the detail goes in the notes.
Lowering a depth takes *Erase* or the long-press dialog.

### Tap on a region (scope *Region*)

| Region before | Brush | Result |
|---|---|---|
| Not burned | a depth | Whole region at the brush depth |
| Same depth as the brush | same | Next step: whole → 1/2 → 1/4 → removed |
| Less severe than the brush | more severe | Brush depth, same area |
| More severe than the brush | less severe | No change; hint "already 3rd degree" |
| Any | *Erase* | Removed |

"Next step" goes to the largest of whole, 1/2 and 1/4 that is below the region's current
area, or removes it when none is; so an area typed in the dialog, such as 0.8 of a 1.5%
region, goes to 1/2 next. Head, neck and trunk regions always behave as scope *Region*.

### Tap on a limb (scope *Whole limb*)

The arm is upper arm, forearm and hand; the leg is thigh, lower leg and foot; on the side
and the view tapped (front or back). The tapped part decides the result: its new depth
and area step, from the table above, are applied to each part of the limb, except that a
part more severe than the brush keeps its depth and area. *Erase* removes the whole limb
on that view. A whole arm, front and back, is two taps.

### Long press

A long press on a region opens `burnDialog` for that region, with any brush selected: for
a custom percent, a depth change downward, or removal. `BodyMapView` gets
`Listener.onLongPress(view, region, nx, ny)`, fired after
`ViewConfiguration.getLongPressTimeout()` while the finger has not moved past the touch
slop. In the *All injuries* view a long press does nothing new.

### Feedback

After each tap the hint line under the mode buttons says what happened, for example
"R forearm (back): 1/2, 2nd degree, 0.75%" or "R hand: already 3rd degree". The shaded
region and its percent pill redraw at once, and the TBSA line under the diagram updates.

### Where the marks sit

A region marked by a tap keeps the tap point (`Injury.at(view, nx, ny)`); a part marked
through *Whole limb* uses `Region.centre()` of that part. Only the burn view draws these
points.

### Logic in core

The rules live in a new core class, `BurnBrush`, so they can be unit-tested without
Android:

```java
public final class BurnBrush {
    public enum Scope { REGION, LIMB }
    /** A depth (null for not recorded), or erase. */
    public static final class Brush { ... }
    /** Applies one tap to c.injuries; returns what changed, for the hint line. */
    public static Result tap(Casualty c, String view, BodyMap.Region tapped, float nx, float ny,
                             Brush brush, Scope scope);
}
```

`Result` lists the regions changed and, for the hint, their area and depth, or says the
tap changed nothing and why. `Ui` only builds the bar, calls `tap` and redraws.

## Requirements

- R1. A whole arm or leg, front and back, in at most 3 taps, picking the scope included.
- R2. No change to the `burn` entry, CoT, XSD or stored cards. A 0.7.1 device shows the
  same burns.
- R3. With no brush selected, a tap opens the burn dialog as in 0.7.2.
- R4. A brush never lowers a region's depth.
- R5. The bar is hidden on cards shown read-only, and in the *All injuries* view.
- R6. Region areas stay within `Burns.regionMax`; totals stay as `Burns.of` computes them
  (superficial not counted).
- R7. Labels in English and zh-TW; zh-TW from `atak_docs` terms (部分皮層（二度）,
  全層（三度）, 表淺（一度）, as in `burn_depth_choices`).
- R8. Buttons at least 48 dp high; the bar wraps to two rows on a phone held upright.

## Tests

Core (`BurnBrushTest`):

- Each row of the region table, front and back regions, left and right.
- The cycle whole → 1/2 → 1/4 → removed, and a typed area going to the next step.
- Severity: a less severe brush changes nothing; a more severe one changes the depth and
  keeps the area; marking order does not change the result (hand 3rd then arm 2nd, and
  arm 2nd then hand 3rd, give the same injuries).
- Whole limb: follows the tapped part; skips a more severe part; erase removes the three
  parts; trunk regions ignore the scope.
- Totals for the four cases in "Goal": 9.5, 36.5, 41.25, and PT 7 + FT 2.5.
- Saving through `CardBridge` writes one `burn` entry per changed region, however many
  taps came before the save.

Phone (test cards with a test prefix only, removed afterwards):

- The four cases, counting taps, then *Save + Send*; the card reopened after an ATAK
  restart shows the same burns and TBSA.
- The pane opens with *2nd (PT)* and *Region* selected; long press opens the dialog; with
  the brush cleared a tap opens it as before.
- A 0.7.1 device (or the 0.7.1 APK on a second device) receives the card and shows the
  same regions, depths and TBSA.
- DD1380 export shows the region percents as before.

## Plan

1. `BurnBrush` in core with its tests.
2. `BodyMapView` long press and `Listener.onLongPress`.
3. Brush bar, hint line and wiring in `Ui`; strings in `values` and `values-zh-rTW`.
4. User manual (English and zh-TW) burn section and the `06_card_burns` screens; CHANGELOG.
5. Phone test as above.

## Decisions (user, 2026-12-21)

- Depth brush plus a whole-limb scope, rather than only adding scope buttons to the
  dialog.
- Tapping a region again with the same brush steps whole → 1/2 → 1/4, and the next tap
  removes the burn.
- One depth per region. Adding a full-thickness share to the `burn` entry, or splitting
  the diagram into smaller regions, was considered and not taken: the first changes the
  sync format and 0.7.1 would show the whole region as full thickness, the second gives
  0.7.1 region names it does not know and makes the targets smaller.
- A region with more than one depth takes the most severe.
- The brush starts on *2nd (PT)* each time the pane opens.
- In the burn dialog the depth is a row of buttons, not a radio list; the selected one is
  filled with the colour of that depth on the figures (asked during the phone test).

## Changes in 0.7.5 (user, 2026-12-22)

- 1/4 is dropped from the tap cycle and the dialog: whole → 1/2 → removed.
- *Erase* is replaced by *Menu*, which opens the dialog on a tap, as 0.7.1 did. The next tap of
  the cycle and the dialog's *Remove* cover erasing. Tapping the selected depth no longer clears it.
- The setting *Marking burns* chooses whether the view starts with a depth or with *Menu*.
- The brush bar is framed and titled *Marking tools*, its rows labelled *Depth* and *Area*, with
  smaller buttons, so that it reads as the controls of the figures.

## Not part of this plan

- Dragging a finger across regions to paint them: it fights the scrolling screen around
  the diagram.
- Children's Lund and Browder values.
