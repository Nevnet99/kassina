# Kassina (kah-SEE-nuh)

A small Clojure library for server-rendered websites.

Kassina returns HTML. The server owns the page. HTMX can swap an island, update the URL, and move focus. Likes come later.

## Documentation

Run the docs site:

```
clojure -M:serve
```

Sessions are optional:

```
clojure -M:auth:serve
```

Then open [http://127.0.0.1:8080](http://127.0.0.1:8080).

- [Getting started](http://127.0.0.1:8080/start)
- [What it is for](http://127.0.0.1:8080/purpose)
- [Guides](http://127.0.0.1:8080/guides)
- [Reference](http://127.0.0.1:8080/reference)

The docs are a Kassina app. Pages live under `pages/`.

```
clojure -M:test
```

Needs Java 21+ and the Clojure CLI.

Design notes from the first chats remain in [`docs/`](./docs/purpose.html).

## Name

Kassina is a frog genus. The library is named in that line with the other frog projects.

Pronounced **kah-SEE-nuh**.
