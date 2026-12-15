---
name: "OTTER"
description: "Minimalist, technology-oriented mobile messaging design system anchored by Deep Navy, Electric Cyan, and Pure White."
---

## Overview

OTTER is a modern mobile messaging application built around intelligent, trustworthy communication. The interface balances deep-navy authority with crisp white and soft blue-gray surfaces, reserving Electric Cyan for active states, read receipts, and unread badges, and Success Green strictly for online presence.

The design style is **Corporate / Modern Minimalism**—flat, geometric, and uncluttered, echoing the clean vector precision of the OTTER mascot mark.

## Colors

The palette preserves OTTER's primary and secondary brand colors alongside contrast-verified semantic roles for light and dark surfaces.

- **Deep Navy (`#082B5B`) & Brand Navy (`#073B70`):** Primary brand ink, outgoing message bubbles, and primary action buttons.
- **Electric Cyan (`#12C8E8`) & Bright Cyan (`#19D5F0`):** Signature brand accents for active states, read receipts, typing indicators, and unread badges.
- **Light Cyan (`#E7F9FD`) & Soft Blue (`#F1F7FC`):** Incoming message bubbles and subtle notification surfaces.
- **Success Green (`#22B573`), Warning Yellow (`#FFC928`), Error Red (`#EF5350`):** Semantic status colors—Success Green is used for online presence.

```yaml
colors:
  deep-navy: "#082B5B"
  brand-navy: "#073B70"
  electric-cyan: "#12C8E8"
  bright-cyan: "#19D5F0"
  pure-white: "#FFFFFF"
  pure-black: "#000000"
  accent-blue: "#219BF1"
  light-cyan: "#E7F9FD"
  soft-blue: "#F1F7FC"
  light-gray: "#F5F7FA"
  border-gray: "#E4EAF0"
  text-primary: "#15263D"
  text-secondary: "#7C8B9C"
  success-green: "#22B573"
  warning-yellow: "#FFC928"
  error-red: "#EF5350"
  light:
    primary: "#082B5B"
    on-primary: "#FFFFFF"
    primary-container: "#073B70"
    on-primary-container: "#FFFFFF"
    secondary: "#00687A"
    on-secondary: "#FFFFFF"
    secondary-container: "#E7F9FD"
    on-secondary-container: "#082B5B"
    tertiary: "#302300"
    on-tertiary: "#FFFFFF"
    tertiary-container: "#4B3800"
    on-tertiary-container: "#FFDF95"
    error: "#EF5350"
    on-error: "#232323"
    error-container: "#FFDAD6"
    on-error-container: "#93000A"
    background: "#F5F7FA"
    on-background: "#15263D"
    surface: "#F5F7FA"
    surface-dim: "#E4EAF0"
    surface-bright: "#FFFFFF"
    surface-container-lowest: "#FFFFFF"
    surface-container-low: "#F1F7FC"
    surface-container: "#E4EAF0"
    surface-container-high: "#DCE4EC"
    surface-container-highest: "#D4DEE8"
    on-surface: "#15263D"
    surface-variant: "#E4EAF0"
    on-surface-variant: "#5A6A7E"
    outline: "#7C8B9C"
    outline-variant: "#E4EAF0"
    inverse-surface: "#082B5B"
    inverse-on-surface: "#FFFFFF"
    inverse-primary: "#19D5F0"
  dark:
    primary: "#19D5F0"
    on-primary: "#082B5B"
    primary-container: "#073B70"
    on-primary-container: "#E7F9FD"
    secondary: "#12C8E8"
    on-secondary: "#082B5B"
    secondary-container: "#004D5A"
    on-secondary-container: "#E7F9FD"
    tertiary: "#FFC928"
    on-tertiary: "#3E2E00"
    tertiary-container: "#4B3800"
    on-tertiary-container: "#FFDF95"
    error: "#FFB4AB"
    on-error: "#690005"
    error-container: "#93000A"
    on-error-container: "#FFDAD6"
    background: "#0B1524"
    on-background: "#F1F7FC"
    surface: "#0B1524"
    surface-dim: "#08101C"
    surface-bright: "#1A2B44"
    surface-container-lowest: "#08101C"
    surface-container-low: "#101E33"
    surface-container: "#15263D"
    surface-container-high: "#1E324D"
    surface-container-highest: "#283E5C"
    on-surface: "#F1F7FC"
    surface-variant: "#283E5C"
    on-surface-variant: "#B6C4D4"
    outline: "#7C8B9C"
    outline-variant: "#283E5C"
    inverse-surface: "#F1F7FC"
    inverse-on-surface: "#15263D"
    inverse-primary: "#073B70"
```

## Typography

OTTER pairs **Red Hat Text** for geometric, crisp headings and sender names with **Radio Canada Big** for highly legible message previews and body text, and **Spline Sans Mono** for timestamps, verification codes, and technical metadata.

```yaml
typography:
  display-lg:
    fontFamily: "Red Hat Text"
    fontSize: 36px
    fontWeight: 700
    lineHeight: 44px
    letterSpacing: -0.5px
  display-lg-mobile:
    fontFamily: "Red Hat Text"
    fontSize: 28px
    fontWeight: 700
    lineHeight: 34px
    letterSpacing: -0.25px
  headline-lg:
    fontFamily: "Red Hat Text"
    fontSize: 24px
    fontWeight: 700
    lineHeight: 30px
    letterSpacing: -0.2px
  headline-md:
    fontFamily: "Red Hat Text"
    fontSize: 20px
    fontWeight: 600
    lineHeight: 26px
    letterSpacing: -0.1px
  title-md:
    fontFamily: "Red Hat Text"
    fontSize: 16px
    fontWeight: 600
    lineHeight: 22px
    letterSpacing: 0px
  body-md:
    fontFamily: "Radio Canada Big"
    fontSize: 15px
    fontWeight: 400
    lineHeight: 22px
    letterSpacing: 0px
  body-sm:
    fontFamily: "Radio Canada Big"
    fontSize: 13px
    fontWeight: 400
    lineHeight: 18px
    letterSpacing: 0px
  label-lg:
    fontFamily: "Red Hat Text"
    fontSize: 14px
    fontWeight: 600
    lineHeight: 20px
    letterSpacing: 0.1px
  label-sm:
    fontFamily: "Red Hat Text"
    fontSize: 11px
    fontWeight: 600
    lineHeight: 16px
    letterSpacing: 0.3px
  mono-sm:
    fontFamily: "Spline Sans Mono"
    fontSize: 11px
    fontWeight: 500
    lineHeight: 16px
    letterSpacing: 0px
```

## Layout & Spacing

The layout uses a **Fluid Grid** on mobile (`390px` viewport) with `16px` horizontal page margins and a strict `4px` / `8px` spacing rhythm. Conversation rows, active-contact strips, and bottom navigation align cleanly to an `8px` grid so touch targets stay at or above `44px`.

```yaml
spacing:
  gutter-xs: 4px
  gutter-sm: 8px
  gutter-md: 12px
  gutter-lg: 16px
  gutter-xl: 24px
  section: 32px
  page-margin: 16px
```

## Elevation & Depth

OTTER uses **Tonal Layers** and **Low-Contrast Outlines** rather than heavy drop shadows. Primary containers sit on `surface-container-lowest` (`#FFFFFF`) over a quiet `surface` (`#F9F9FE`) canvas, separated by `1px` `outline-variant` hairlines only where needed. Floating action buttons and sticky docks use subtle, diffused navy-tinted elevation without glassmorphism or blur.

## Shapes

The shape language echoes the OTTER app icon's generously rounded squircle and smooth speech-bubble geometry. Cards and search inputs use `16px` (`lg`), buttons and filter chips use `9999px` (`full`) pills, and avatars are circular with a `2px` status ring.

```yaml
rounded:
  sm: 6px
  DEFAULT: 12px
  md: 16px
  lg: 20px
  xl: 28px
  full: 9999px
```

## Motion & Micro-interaction

Interactions feel crisp and immediate—tap feedback lands in `100ms`, while sheets and conversation threads transition in `220ms` with a smooth deceleration curve. Nothing loops or pulses purely for decoration.

```yaml
motion:
  state-change:
    duration: 100ms
    delay: 0ms
    timingFunction: ease-out
  surface-enter:
    duration: 220ms
    delay: 0ms
    timingFunction: cubic-bezier(0.2, 0, 0, 1)
  surface-exit:
    duration: 150ms
    delay: 0ms
    timingFunction: cubic-bezier(0.3, 0, 1, 1)
```

## Voice & Content Strategy

- **Tone of voice:** Clear, calm, and direct—never wordy or robotic.
- **Capitalisation:** Sentence case for message previews, search placeholders, and empty states; concise Title Case for tab labels and section headers.
- **Numbers & timestamps:** Use `tabular-nums` for unread counts and timestamps (`9:41 AM`, `Yesterday`, `2m`).

## Components

Component implementations live as individual HTML sticker sheet files in
`components/`. Each file contains the canonical, styled HTML components with
`<!-- COMPONENT: name -->` comment markers. Read each file before use.

- **Avatar** → `@components/avatar.html` — `avatar-image`, `avatar-editable`
- **Badge** → `@components/badge.html` — `badge-numeric`, `badge-dot`
- **Button** → `@components/button.html` — `button-primary`, `button-icon`, `button-with-icon`
- **Searchbar** → `@components/searchbar.html` — `searchbar-standard`, `searchbar-with-suggestions`
- **Typography** → `@components/typography.html` — `typography-display`, `typography-body`, `typography-label`
