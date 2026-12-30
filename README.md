# TrickCardDSL

Artifact for the TrickCardDSL domain-specific language and its executable Zwanzigerrufen (20er Rufen) specification. The repository contains the Ecore metamodel, the canonical Tarock_20_Rufen game definition, the ZwanzigerrufenExecution Henshin transformation module, a fresh-match seed instance, and a browser card-table UI driven by the Henshin interpreter.

Please cite the accompanying paper.

## Repository layout

```
TrickCardDSL/
  TrickCardDSL.ecore                 Metamodel
  Tarock_20_Rufen.xmi                Canonical 20er Rufen specification
  ZwanzigerrufenExecution.henshin    Executable Henshin rules
  seed.xmi                           Fresh-match seed (SETUP)
ui/
  src/                               Java GameServer and Henshin session
  web/                               Card-table HTML, CSS, and JavaScript
  play.mjs                           Node launcher: compile and start the UI
lib/                                 EMF 2.x, Henshin 1.8, ASM 9.5, Nashorn 15.4
Dockerfile
docker-compose.yml
run-game.sh
run-game.bat
LICENSE
NOTICE
```

## Prerequisites

- JDK 17
- Optional: Docker with Docker Compose
- Optional: Node.js, to launch the UI with `node ui/play.mjs`

## Local run

From the repository root:

```bash
node ui/play.mjs
```

Or compile and start the server directly:

```bash
javac -encoding UTF-8 -cp "lib/*:ui/src" -d ui/bin ui/src/*.java
java -cp "lib/*:ui/bin" GameServer
```

On Windows, use `;` instead of `:` as the classpath separator.

Open http://localhost:8765. A new session starts from `TrickCardDSL/seed.xmi` in the SETUP phase of Zwanzigerrufen.

## Docker run

```bash
docker compose up --build
```

Or use the helper scripts `./run-game.sh` (Linux/macOS) or `run-game.bat` (Windows). The UI is served at http://localhost:8765. Stop the container with `docker compose down`.

## License

This artifact is licensed under the Apache License, Version 2.0. See `LICENSE` and `NOTICE`. Redistributed third-party JARs remain under their original licenses as listed in `NOTICE`.
