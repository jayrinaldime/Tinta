# Future UI Concept: Option 5 — Top Tabs + Vertical FAB Menu Deck

> **Status:** Saved for future exploration (v1.2+ / post-Option 4 redesign).
> **Origin:** Studio layout redesign exploration (2026-12-26).

## Concept Overview
Keep **Studio | Slideshow** as a top segmented tab switcher directly below the project/display header, maximize the E-Ink bezel canvas height, and replace the persistent bottom editing toolbar with an **expandable bottom-right Floating Action Button (FAB)** that fans open a **vertical labeled menu deck** right above the user's thumb.

```text
+-----------------------------------+
| Memes v          [o 32:46:17 97%] |
| [   Studio   |   Slideshow (6)  ] |
|                                   |
|      +---------------------+      |
|      |                     |      |
|      |    E-Ink Canvas     |      |
|      |   (Max height,      |      |
|      |    uncluttered)     |      |
|      |                     |      |
|      +---------------------+      |
|                                   |
|                    [ New Canvas ] |  <-- Vertical menu deck
|                    [ Pick Photo ] |      (expands upward when
|                    [ Background ] |       FAB is tapped;
|                    [ Add Text   ] |       dismisses on tap
|                    [ Sticker    ] |       outside or tool pick)
|                    [ Shapes     ] |
|                    [ Rotate     ] |
|                    [ Compare    ] |
|                                   |
| [Save] [Upload]              (✕)  |  <-- Bottom-right FAB
+-----------------------------------+
```

## Key Design Details
- **Collapsed State:**
  - The canvas sits cleanly centered with no toolbar chrome competing for attention.
  - Bottom-left: compact **Save** and **Upload** pills (1 tap, always reachable).
  - Bottom-right: single primary **FAB (`+` / Tools)** resting in the natural right-handed thumb zone.
- **Expanded State:**
  - A subtle dark scrim (`45%` alpha) dims the canvas; tapping the scrim or FAB collapses the deck.
  - Each tool appears as a labeled pill (`New Canvas`, `Pick Photo`, `Background`, `Add Text`, `Sticker / Shape`, `Portrait / Landscape`, `Compare Original`) stacked vertically from bottom to top, with the most-used tools closest to the thumb.
- **Pros vs. Option 4 (Bottom Scrollable Bar):**
  - Every tool gets a clear human-readable label (zero icon guesswork).
  - Largest possible canvas preview area when collapsed.
  - Great one-handed right-thumb ergonomics.
- **Trade-off (Why Option 4 was chosen first):**
  - Requires 1 extra tap (`FAB → Tool`) on every edit action, whereas Option 4 keeps editing tools 1 tap away in a single pinned-Save/Upload bottom bar.
