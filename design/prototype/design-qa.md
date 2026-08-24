# Apate Android Prototype — Design QA

## Evidence

- Source visual truth: `../exports/main-reference-390x844.png`
- Browser-rendered full preview: `../exports/main-preview-final.png`
- Normalized implementation: `../exports/implementation-final-390x844.png`
- Combined comparison: `../exports/qa-comparison-final.png`
- Source pixels: 853 × 1844, normalized to 390 × 844.
- Implementation device screen: Pixel 10 at 427 × 952 CSS px, device scale factor 1.
- Implementation content comparison: Android status/navigation chrome excluded, 427 × 840 content normalized to 390 × 844.
- Comparison state: disguise mode, automatic disguise selected, in-place output selected, idle action.

## Full-view comparison

The final combined comparison was opened and inspected at its native 780 × 844 size. The implementation preserves the source hierarchy and art direction: Outfit Black brand title, top-right pill mode selector, 3D blue document hero, horizontal format choices, smoked output panel and long elliptical cobalt CTA. Section order, major proportions and the black-to-blue tonal balance remain consistent after adapting the generated 390 × 844 concept to the Pixel 10 safe areas.

Focused region crops were not required for the final pass because the native combined comparison keeps the header, hero/file block, selector controls, panel type and CTA legible at 1:1. The raster hero, type weights and small-format labels were additionally inspected in the browser at the unscaled 427 × 952 Pixel screen.

## Required fidelity surfaces

- Fonts and typography: PASS. Outfit 900 is used for the English brand title; Outfit 500 for file/Latin labels; Noto Sans SC 600 for Chinese headings/actions and 400 for body copy. File-name truncation was removed for the reference sample.
- Spacing and layout rhythm: PASS. Header, hero, format rail and output panel remain distinct; the 66dp pill CTA is visible without overlap on Pixel 10. Shorter screens retain vertical scrolling.
- Colors and tokens: PASS. Near-black base, cobalt ambient field, smoke panel, blue selected states and blue CTA follow the approved Candidate C palette and `tokens.json`.
- Image quality and asset fidelity: PASS. The approved generated 3D document asset is used directly. A transparent post-processed hero removes the square raster boundary; no CSS/SVG imitation replaces it.
- Copy and content: PASS. Windows Apate v1.4.x compatibility remains explicit; the in-place performance claim is scoped to the current capability state in the handoff specification.
- Icons: PASS. Radix UI icons provide a single consistent line family for change, file, download and check actions.
- Accessibility: PASS for prototype scope. Controls expose semantic tabs/radios, selected state is not color-only, touch areas are at least 48dp for primary controls, and processing/success text is announced through the action label.

## Interaction verification

Browser-tested on Pixel 10:

- Disguise → Reveal mode switch: PASS.
- Format selection (`MP4`): PASS; `aria-checked=true`.
- Output selection (`Save as`): PASS; `aria-checked=true`.
- Start reveal → processing state: PASS.
- Processing → success state after mock completion: PASS.
- Browser console warnings/errors: none.
- Runtime integrity: `npm run check:runtime` passed for all 28 protected files.
- Production build: `npm run build` passed.
- Sites packaging tests: `npm run test:sites` passed (4/4).
- Template Playwright runtime suite: not executed because this machine does not have Playwright's separate Chromium binary installed. The same rendered build and primary Apate interactions were verified through the connected in-app Chromium browser; no browser binary was downloaded solely for this design task.

## Comparison history

### Pass 1

- P2: Brand title was optically too large and the selected filename truncated.
- P2: Hero raster showed a dark rectangular boundary and omitted the source's quick in-place copy.
- Fix: Reduced title/file scale, restored the support copy and regrouped the file action row.

### Pass 2

- P2: The square raster boundary remained visible and the 3D hero was too small relative to the source.
- Fix: Generated a transparent hero asset from the approved raster and increased its visual scale while preserving the layout slot.

### Final pass

- No actionable P0, P1 or P2 differences remain.
- P3 accepted: Pixel 10 safe areas make the file hero/text balance slightly more compact than the chrome-free generated source; this is an intentional Android platform adaptation.
- P3 accepted: The coded CTA has a slightly flatter cobalt highlight than the raster mock so it remains stable and implementable in Compose.

## Final result

final result: passed
