# Training Materials

This repository includes comprehensive Spring AI training materials:

## Core Materials
- **`slides.md`** - Interactive Slidev presentation
- **`labs.md`** - 16 progressive lab exercises
- **`README.md`** - Complete setup and usage guide
- **`AGENTS.md`** / **`CLAUDE.md`** - Project guidance

## Exported Presentations
The slides PDF is built automatically by GitHub Actions on every push to `main` that touches `slides.md`, and published to the rolling [`slides-latest` release](https://github.com/kousen/Spring_AI_Training_Course/releases/latest). Exports are not committed to the repository.

## Assets
- **`public/images/`** - Presentation images for Slidev
- **`package.json`** - Slidev dependencies and export configuration

## Usage

### Interactive Presentation
```bash
npm ci
npm run dev
```

### Local PDF Export
```bash
npm run export   # writes spring-ai-slides.pdf (git-ignored)
```

Use Node.js 24 for the slide build, as in CI. The optional provider labs need a separate live rehearsal.
