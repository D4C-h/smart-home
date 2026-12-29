FROM node:22-alpine AS build
WORKDIR /app/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/src src
COPY frontend/public public
COPY frontend-next /app/frontend-next
RUN node node_modules/vite/bin/vite.js build ../frontend-next

FROM nginx:1.28-alpine
COPY frontend/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/frontend-next/dist /usr/share/nginx/html
