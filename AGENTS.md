# Course repository guidance

- `main` contains complete reference implementations. Starter code lives in
  `labs.md`; do not add TODO stubs to the reference code. The historical
  two-branch layout is preserved at `starter-1.1.7` and `spring-ai-1.1.7`.
- Use the JDK 17 toolchain configured in Gradle. `build.gradle.kts` is the source
  of truth for Spring Boot and Spring AI versions. When they change, also update
  `README.md`, `labs.md`, `slides.md`, and the RAG fixture in
  `src/main/resources/rag/spring-ai-course.md`.
- Run `./gradlew verifyCourse` for checks that do not call external model APIs.
  Run provider-backed labs intentionally with the prerequisites in `README.md`.
  Keep provider keys out of commits and local fixture tests.
- Build the slides with Node.js 24, `npm ci`, and `npm run build`. Do not commit
  slide exports; the `main` workflows publish the site and rolling PDF.
- Follow the issue and dated-snapshot conventions in `CLAUDE.md`. Do not merge
  working course updates into historical starter or solutions material.
