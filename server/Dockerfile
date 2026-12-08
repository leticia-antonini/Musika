FROM oven/bun:1 AS deps
WORKDIR /app
COPY package.json bun.lock ./
RUN bun install --frozen-lockfile --production

FROM oven/bun:1
WORKDIR /app
ENV NODE_ENV=production \
    MUSIKA_PORT=4533 \
    MUSIKA_LIBRARY_DIR=/music \
    MUSIKA_DATA_DIR=/data
COPY --from=deps /app/node_modules ./node_modules
COPY package.json tsconfig.json ./
COPY src ./src
VOLUME ["/music", "/data"]
EXPOSE 4533
CMD ["bun", "src/index.ts"]
