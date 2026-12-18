FROM node:22-alpine AS build
WORKDIR /src
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
RUN npm run build

# nginx serves the app and proxies /api to the API service, so the browser sees one origin.
# The unprivileged image runs every nginx process, including the master, as user 101.
FROM nginxinc/nginx-unprivileged:1.31-alpine
# Pull in security fixes released after the base image was built (needs root for a moment).
USER root
RUN apk upgrade --no-cache
USER 101
COPY nginx.conf.template /etc/nginx/templates/default.conf.template
COPY --from=build /src/dist /usr/share/nginx/html
ENV PORT=8080 API_UPSTREAM=http://api:8080
EXPOSE 8080
