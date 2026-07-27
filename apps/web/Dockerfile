FROM node:24-alpine AS build

WORKDIR /workspace
RUN corepack enable
COPY package.json pnpm-lock.yaml pnpm-workspace.yaml ./
COPY apps/web/package.json apps/web/package.json
RUN pnpm install --frozen-lockfile
COPY apps/web apps/web
ARG NEXT_PUBLIC_API_BASE_URL=http://127.0.0.1:8080
ENV NEXT_PUBLIC_API_BASE_URL=${NEXT_PUBLIC_API_BASE_URL}
RUN pnpm build:web

FROM node:24-alpine

WORKDIR /app
ENV NODE_ENV=production
ENV HOSTNAME=0.0.0.0
ENV PORT=3000
RUN addgroup --system --gid 10001 huaweidb \
    && adduser --system --uid 10001 --ingroup huaweidb huaweidb
COPY --from=build --chown=huaweidb:huaweidb /workspace/apps/web/.next/standalone ./
COPY --from=build --chown=huaweidb:huaweidb \
    /workspace/apps/web/.next/static ./apps/web/.next/static

USER 10001:10001
EXPOSE 3000
CMD ["node", "apps/web/server.js"]
