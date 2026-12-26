# Multi-stage edge proxy image: builds the frontend SPA bundle and serves it
# directly from the outer nginx proxy alongside /api/ proxying to Tomcat.
# Build context is the repository root (`.`), e.g.:
#   docker build -f nginx-proxy/Dockerfile -t nginx-proxy .
# nginx-proxy/Dockerfile.dockerignore restricts the context to nginx-proxy/
# and frontend/ only.

# ---- frontend-build: compile static Vite dist/ (platform-independent) ----
FROM --platform=$BUILDPLATFORM node:20.20-alpine AS frontend-build
RUN apk update && apk upgrade && apk add --no-cache bash
WORKDIR /app
ENV PATH=/app/node_modules/.bin:$PATH
COPY frontend/package.json frontend/package-lock.json ./
# The module SDK is a workspace package: npm ci needs its manifest to be present.
COPY frontend/packages ./packages
# legacy-peer-deps: React 17 + @carbon/react v1.15 genuinely requires it.
# Durable fix lands in #3452 (pnpm migration, epic #3449 M1.f).
# Cypress runs in dedicated E2E jobs; app images do not need its binary.
RUN CYPRESS_INSTALL_BINARY=0 npm ci --legacy-peer-deps
COPY frontend/ ./
RUN npm run build

# ---- runtime: outer edge nginx serving dist/ and proxying /api/ ----
FROM nginx:1.27-alpine

USER root
RUN apk update && apk upgrade && apk add --no-cache curl bash

COPY --from=frontend-build /app/dist /usr/share/nginx/html
COPY nginx-proxy/healthcheck.sh /healthcheck.sh
RUN chown nginx:nginx /healthcheck.sh && chmod 770 /healthcheck.sh

# ADD nginx-proxy/docker-entrypoint.sh /docker-entrypoint.sh
# RUN chmod +x /docker-entrypoint.sh

# ENTRYPOINT ["/docker-entrypoint.sh"]
EXPOSE 80 443
