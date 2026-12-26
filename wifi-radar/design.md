# WiFi Radar: design notes

Direction: **sharpen the radar**. Keep the phosphor-scope identity, but make it read
like a measuring instrument, not a movie prop. The screen gives equal space to the
radar (where things are) and the list (what they are).

## What the average version would do (avoid)
- Tracked monospace capital eyebrows on every card ("TRACKING", "DIRECTION FINDER"),
  plus all-caps status lines ("▲ GETTING WARMER"). Use sentence case.
- Emoji as icons (🧭 🔈 ✕ ⬆). Use one inline SVG icon set, 1.75px stroke.
- Neon glow on everything. Glow belongs only to the sweep and the live dot.
- Every card looks the same. The live card is raised; the list sits flat.
- Labels that pile up in the centre and tiny grey 11px text.

## Palette (dark only: it is a scope, and runs at night)
| token | value | role |
|---|---|---|
| `--bg` | `#050f0a` | dominant: page |
| `--panel` | `#0a1a12` | support: cards |
| `--raised` | `#0f261a` | the live/tracking card |
| `--ink` | `#e6f5ec` | primary text |
| `--ink-2` | `#a3c4b1` | secondary text (AA on panel) |
| `--ink-3` | `#7d9e8b` | tertiary, never essential (AA on panel) |
| `--phos` | `#5cf59a` | sharp accent: live data, primary action, sweep |
| `--strong/--fair/--weak` | `#5cf59a / #ffcf5a / #ff7a66` | signal only |

## Type
System UI for words, monospace (tabular) for numbers and channels only.
Scale: 12.5 (meta) / 15 (body) / 20 (card title) / 56 (live dBm).

## Space, shape, motion
Spacing 4 / 8 / 12 / 16 / 24. Radius 14 cards, 10 controls, 999 chips.
UI transitions 160 ms ease-out. Sweep 4 s linear. With `prefers-reduced-motion`
the sweep stops and nothing blinks.

## Radar rules
- The range zooms to fit the networks you can see (5 / 10 / 20 / 50 / 100 m).
- Labels never overlap: placed strongest first, the rest show on hover.
- Ring labels run along the upper-right diagonal, away from the axes.

## Voice
Plain, second person, short. Numbers carry units. Say what to do next.

## Tabs (Radar, Fix my WiFi, and Walk map on Android)
- The person has a problem ("bad in the bedroom"), not a tab in mind: the first card has one main button, "Test my WiFi here", that leads straight to an answer. Don't add a tab for something that fits under it.
- The worst result is the most important one. No connection is a recorded result (cross, "No signal"), never an error.
- Lead with one plain sentence that says what to do. Numbers and charts come after it.
- Signal steps are the same everywhere: good above -60, fair above -70, weak below. On maps they differ in shape too: circle, square, triangle, cross.
- Never claim more than was measured: mark the strongest spot, not "the router"; distances are words, not metres; a direction only shows when it beats chance; and a check that couldn't finish is not "fine".
- Replacing or deleting something the person made asks first. Interrupted work is saved and can be resumed.
- The headline and the map are computed from the same spots, so they can never disagree. Same-named rooms far apart are different rooms.
- Signal wobbles by a few dB on its own. Under 5 dB is "steady" while tracking, under 6 dB is "about the same" between tests.
- Ask instead of guessing when only the person knows: "Back in Bedroom" or "Another bedroom", "Are you back where you started?"
