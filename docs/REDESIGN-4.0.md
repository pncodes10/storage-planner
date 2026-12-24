# Redesign 4.0: one way in to review the plan

The owner agreed this list of changes (mockups: `docs/review-flow-mockup.html` / `.png`, `docs/home-mockup.png`,
`docs/copies-cards-mockup.html` / `.png`). It is released as **4.0.0** once built: it redesigns the main flow.

## The changes

1. **Home has three states** (mockup screens 1, 1b, 1c).
   - Idle: storage meter, a "Start analysing" card, "what it looks for" (copies, blurry, similar, big videos, old
     downloads, APKs...), "freed so far" (from the history of past clean-ups) and a tip.
   - Running: progress, pause / stop, "found so far" (running counts and size), and a "Review plan" button that is
     usable as soon as anything is found.
   - Done: a plan card (frees X, reviewed X of Y, "Review plan"), biggest wins, space by type, inside your apps, freed
     so far.
2. **Review plan screen** (the single entry point, mockup 2): "Frees X" split into delete / compress / keep, "Reviewed
   X of Y" with a progress bar, a "Continue reviewing" button (opens the first type and section not fully reviewed),
   type cards (photos, videos, music, documents, APKs, archives, other) each with a tick when fully reviewed, and
   "Finalize and clean up" at the bottom.
3. **Type screen** (mockup 3): counts and progress for that type, then section cards (exact copies, duplicates,
   blurry, similar, group photos, shots / screenshots, big files, old files ... whatever reasons the plan has), each
   with a tick when every planned file in it has been reviewed.
4. **Section screen** (mockups 4, 4b, 4c, 4d): a grid / cards switch; pinch to zoom between three grid sizes (small,
   medium, large); files grouped (a copy group, a burst) with a tick per group once seen; scrolling past a file counts
   as reviewed (same rule as now: at least half visible after the list rested 1 s); a "Mark the rest reviewed" button.
5. **Copy cards: one group per card** (copies mockup). The best copy (★) is shown large; the other copies sit in a
   row below in smaller tiles. Tapping a tile swaps that copy into the large window; the best copy then sits in the row
   with a ★ in its corner, a gold outline and the word "best".
6. **Actions per copy and per group.** Each copy has keep / compress / delete. Group buttons: Keep all, Compress all,
   Delete the others (never deletes the ★ copy). Compress is greyed out where it is not possible for that file. In the
   grid, long-press a file to open the actions.
7. **Standard action icons across the whole app**, from one helper (e.g. `Ui.actionIcon(action)` / `Ui.actionChip`):
   keep = blue ✓ (`ic_check_circle`), compress = purple ⇲ (`ic_compress`), delete = orange 🗑 (`ic_trash`). Every place
   that shows a file will be kept, compressed or deleted uses them (plan lists, cards, deck, grids, confirm screen...).
8. **Reviewed state persists** until the next analysis (it is the existing `seen.txt` plus explicit decisions; cleared
   when a new analysis starts or at finalize).
9. **Planned files = delete + compress + moved-to-keep** (a file the plan suggested acting on but the user kept still
   counts as a planned file that needs review). "Reviewed X of Y" counts over these.
10. Release as **4.0.0**.
11. **Type cards lead with the planned figures**: e.g. "4 to delete · frees 12 MB", with the type's total size second
    ("65 MB of music in all"). Today the card shows only the total size of every file of the type (`tt.files`,
    `tt.size` in `PlanScreen.typeRow`), which reads as if all of it were planned.

## Rules that must not change

- Plan logic (`core/FinalPlan`, rules, the trained model, the guard) is not touched; this is a UI redesign over the
  same `PlanStore.entries` / `FinalPlan` data. Decisions keep going through `PlanStore.decide(..., you)` and seen files
  through `PlanStore.saw()`, so learning keeps working.
- Existing screens that are not part of the flow (Lab, Rules, Settings, Train, etc.) stay reachable (Settings or an
  overflow).
