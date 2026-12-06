# Contributing

## Commit messages

Every commit message and pull request title follows [Conventional Commits 1.0.0](https://www.conventionalcommits.org/en/v1.0.0/):

```
<type>(<scope>): <summary>

[optional body]

[optional footer(s)]
```

- **Types:** `feat`, `fix`, `docs`, `style`, `refactor`, `perf`, `test`, `build`, `ci`, `chore`, `revert`
- **Scopes:** `helper`, `tv`, `site` (the website in `docs/`), `docs` (setup docs), `readme`, `deps`
- Write the summary in the imperative, lower case, no full stop: `fix(tv): keep focus on the tile after closing full screen`
- Mark a breaking change with `!` after the scope and a `BREAKING CHANGE:` footer, for example when the helper's API changes so older TV apps can't talk to it

## Before you open a pull request

- Helper: `cd helper && npm start` runs, and `npm run pair` pairs a TV
- TV app: `cd tv && ./gradlew assembleRelease` builds
- Never commit `helper/data/` (it holds the Ring token and paired keys) or any password, token or key
