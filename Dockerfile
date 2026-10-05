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
RUN npx shadow-cljs release app \
 && mkdir -p /client \
 && cp -r public/s public/fonts /client/ \
 && cp -r target/next/js /client/js \
 && cp src/html/index.html src/html/sw.js /client/

FROM rust:1-bookworm AS server
WORKDIR /src
COPY server/Cargo.toml server/Cargo.lock ./
COPY server/migrations migrations
COPY server/src src
RUN cargo build --release

FROM debian:bookworm-slim
RUN apt-get update && apt-get install -y --no-install-recommends ca-certificates && rm -rf /var/lib/apt/lists/*
COPY --from=server /src/target/release/boards-server /usr/local/bin/boards-server
COPY --from=client /client /app/client
ENV CLIENT_DIR=/app/client BIND=0.0.0.0:8080
EXPOSE 8080
CMD ["boards-server"]
