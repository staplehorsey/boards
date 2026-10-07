# Boards: the client (ClojureScript) and the server (Rust) in one image.

FROM eclipse-temurin:21-jdk AS client
RUN apt-get update && apt-get install -y --no-install-recommends nodejs npm && rm -rf /var/lib/apt/lists/*
WORKDIR /src
COPY package.json package-lock.json shadow-cljs.edn ./
RUN npm ci --ignore-scripts
COPY src/cljs src/cljs
COPY src/js src/js
COPY src/test src/test
COPY src/html src/html
COPY public/s public/s
COPY public/fonts public/fonts
# The release (scripts/dist-server.mjs passes the root package.json's).
ARG BOARDS_VERSION=dev
RUN npx shadow-cljs release app --config-merge "{:closure-defines {app.version/version \"${BOARDS_VERSION}\"}}" \
 && mkdir -p /client \
 && cp -r public/s public/fonts /client/ \
 && cp -r target/next/js /client/js \
 && cp src/html/index.html src/html/sw.js /client/

FROM rust:1-bookworm AS server
WORKDIR /src
COPY server/Cargo.toml server/Cargo.lock ./
COPY server/migrations migrations
COPY server/src src
COPY server/build.rs build.rs
ARG BOARDS_VERSION=
RUN BOARDS_VERSION="${BOARDS_VERSION}" cargo build --release

# One container for Personal and Team (docs/EDITIONS.md): the server, the
# client, Postgres (used when DATABASE_URL isn't set) and Caddy (used when
# DOMAIN is set). Everything it keeps is under /data.
FROM caddy:2 AS caddy

FROM debian:bookworm-slim
RUN mkdir -p /etc/postgresql-common \
 && echo 'create_main_cluster = false' > /etc/postgresql-common/createcluster.conf \
 && apt-get update \
 && apt-get install -y --no-install-recommends ca-certificates postgresql-15 chromium fonts-liberation fonts-noto-color-emoji \
 && rm -rf /var/lib/apt/lists/*
COPY --from=caddy /usr/bin/caddy /usr/local/bin/caddy
COPY --from=server /src/target/release/boards-server /usr/local/bin/boards-server
COPY --from=client /client /app/client
COPY deploy/entrypoint.sh /usr/local/bin/boards-entrypoint
ENV CLIENT_DIR=/app/client BIND=0.0.0.0:8080 DATA_DIR=/data
VOLUME /data
EXPOSE 8080 80 443
HEALTHCHECK --interval=30s --timeout=5s --start-period=30s CMD ["boards-server", "healthcheck"]
ENTRYPOINT ["boards-entrypoint"]
CMD ["boards-server"]
