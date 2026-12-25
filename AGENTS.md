@./README.md
@~/.agents/instructions/agents.md

- Red-green: write the failing test first, then the minimum code. Judge
  coverage by the defects caught at seams: the server's launch, its health
  answer, the restart policy.
- Comments explain intent, invariants and side effects of non-obvious code.
  Never what the code does, never history or rationale.
- No Markdown beyond `README.md` and `AGENTS.md`.
- `server-version` names the server release the app packs; `make server`
  rebuilds `build/jniLibs/` when it changes. The app may assume that
  release's environment variables and health answer.
- The app's version is `M.m.N`, its `versionName`. `M.m` is stated once,
  in `versionName` in `app/build.gradle.kts`, and only the owner raises it;
  nothing automated does. `N`, also the `versionCode`, is
  `git rev-list --count HEAD`, read by Gradle at build time and never
  committed. A shipped APK or a tag needs full history; a shallow clone
  builds with a wrong `N`.
