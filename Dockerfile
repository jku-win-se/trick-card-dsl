# Stage 1: Compile and smoke-check the published UI
FROM eclipse-temurin:17-jdk-jammy AS build

WORKDIR /app

# curl is used by the compile-and-start smoke check
RUN apt-get update && \
    apt-get install -y --no-install-recommends curl && \
    rm -rf /var/lib/apt/lists/*

# Redistributed EMF, Henshin, ASM, and Nashorn JARs
COPY lib/ /app/lib/

# Java sources for the card-table server
COPY ui/src/ /app/ui/src/

# Model, transformation, seed, and web assets required to start GameServer
COPY TrickCardDSL/ /app/TrickCardDSL/
COPY ui/web/ /app/ui/web/

RUN mkdir -p ui/bin && \
    javac -encoding UTF-8 -cp "lib/*:ui/src" -d ui/bin ui/src/*.java

# Compile-and-start smoke check: GameServer must serve a SETUP match
RUN java -cp "lib/*:ui/bin" GameServer 8765 > /tmp/gameserver.log 2>&1 & \
    pid=$!; \
    ok=0; \
    for i in $(seq 1 30); do \
      if curl -fsS http://127.0.0.1:8765/api/state | grep -q '"phase":"SETUP"'; then \
        ok=1; \
        break; \
      fi; \
      sleep 1; \
    done; \
    kill "$pid" >/dev/null 2>&1 || true; \
    wait "$pid" >/dev/null 2>&1 || true; \
    if [ "$ok" -ne 1 ]; then \
      echo "GameServer smoke check failed"; \
      cat /tmp/gameserver.log; \
      exit 1; \
    fi

# Stage 2: Slim JRE Runtime
FROM eclipse-temurin:17-jre-jammy

# Install curl for container health check
RUN apt-get update && \
    apt-get install -y --no-install-recommends curl && \
    rm -rf /var/lib/apt/lists/*

# Create non-root user and persistent saves directory
RUN groupadd -g 1000 gameuser && \
    useradd -u 1000 -g gameuser -m -s /bin/bash gameuser

WORKDIR /app

RUN mkdir -p /app/saves && chown -R gameuser:gameuser /app

# Copy compiled backend and runtime libraries from build stage
COPY --chown=gameuser:gameuser --from=build /app/lib/ /app/lib/
COPY --chown=gameuser:gameuser --from=build /app/ui/bin/ /app/ui/bin/
COPY --chown=gameuser:gameuser ui/web/ /app/ui/web/

# Copy published TrickCardDSL artifacts
COPY --chown=gameuser:gameuser --from=build /app/TrickCardDSL/ /app/TrickCardDSL/

ENV PORT=8765
EXPOSE 8765

HEALTHCHECK --interval=5s --timeout=3s --start-period=5s --retries=3 \
    CMD curl -fsS http://127.0.0.1:${PORT}/api/state || exit 1

USER gameuser

CMD ["sh", "-c", "exec java -cp 'lib/*:ui/bin' GameServer ${PORT}"]
