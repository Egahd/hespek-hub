# Present Pro — "A living garden" design spec

Reference: the cozy-farm feeling (warm, hand-made, collecting and growing things, soil/wood/leaf).
Skip: pixel art, dense busy screens, and anything copied from a real game's art or UI.
Must stay: dark mode (= the night garden).

## The idea
Your phone time is a garden. Every time you choose life, you plant something.
Home *is* the garden: a living scene whose sky follows the real time of day, with a
plot that fills with plants as you turn back from feeds. Levels grow the garden
itself (fence, path, pond, tree). The UI sits on the scene like hand-made signs and
seed packets, not like a dashboard of cards.

## Slop to avoid (what the average AI version of this app looks like)
1. A stack of identical white rounded cards with the same radius and shadow
   (what Home is today): level card, quest card, garden card, tiles, goal card…
2. Three equal coloured stat tiles ("0 pauses / 0 turned back / 0 let in").
3. Tracked capital eyebrows above every heading ("LEVEL 1", "YOUR GARDEN").
4. Cream + forest green + rounded sans "wellness app" with a sprout logo;
   or cream + serif + rust red.
5. Emoji as icons, glossy gradient badges on everything.
6. Pixel art / Stardew look-alike sprites (reference SKIP).
7. A long scroll on the Home screen of an app about scrolling less.

## Palette (each colour has one job)
Dominant — the sky (changes with time of day; light theme)
- dawn  #F6C9A8 → #FBE8D2
- day   #A9D8EC → #E9F4EE
- dusk  #E9A07A → #F3D3B5
Night (dark theme, and after sunset when System): #141A33 → #2B2E52, fireflies #F7E39A

Support — the land
- meadow  #7FB069 (light) / #2F4A35 (night)
- hedge   #4E8A45 / #23392A
- soil    #6B4428 / #3A2618
- wood    #B07A45 (sign boards), wood-dark #7C5230 (edges, grain lines)
- paper   #FFF6E4 (seed packets, panels) / night paper #2A2420

Accent — the sun (one sharp accent, used for the main action and rewards only)
- sun gold #F2B33D, pressed #D99A22
Text
- ink #2E2216 on paper/sky; night ink #F4EBDD; muted #7A6652 / night #B8A68F
Status (never used decoratively): warning #C2410C (light) / #FF9A5C (night)

## Type
- Display: Fredoka SemiBold/Bold (rounded, hand-lettered feel) — titles, numbers, buttons
- Body: Nunito SemiBold/Bold — everything else
- Scale (sp): 34 display · 22 title · 17 body · 13 caption. Nothing smaller than 13.
- No tracked all-caps eyebrows. Section names are plain sentence case.

## Shape, spacing, depth
- Spacing: 4 · 8 · 12 · 16 · 24 · 32
- Wood signs: radius 14, 3dp darker "edge" underneath, 2 faint grain lines.
- Seed packets: radius 10, folded-top notch, paper colour, illustrated by a tiny plant.
- Buttons: radius 16, 4dp ledge, press moves down 4dp. Main action = sun gold with ink text.
- Only signs and packets have a ledge; plain text sits straight on the scene.

## Motion
- Growth: 600 ms spring (damping 0.5) — plants pop up, garden extras appear.
- Standard: 220 ms ease-out for screen and panel changes.
- Ambient: clouds drift (60 s loop), grass sway (3 s), fireflies at night. All ambient
  motion is switched off when the phone's "remove animations" setting is on.

## Images
- Everything drawn in code (vector shapes), soft flat colour with gentle shading,
  no outlines, no pixels. Plants: sprout → leafy → flowering → small tree.
- Icons: Material Symbols Rounded, plain (no glossy badges), ink colour, 24 dp.

## Voice
- Short, warm, plain. "You planted 3 today." not "Unlock your potential".
- Numbers over adjectives. No invented claims.

## Touch & access
- Touch targets ≥ 48 dp. Body text ≥ 17 sp on scene, contrast AA on paper and wood.
- Every icon-only button has a content description.
