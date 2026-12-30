FROM node:20-alpine AS build-stage
WORKDIR /app
COPY package*.json ./
RUN npm ci
COPY . .
# The public addresses, baked into the bundle. Without them the UI calls http://localhost:8093 and :8080.
ARG VITE_FINANCE_URL
ARG VITE_FARM_API_URL
ARG VITE_FARM_APP_URL
ARG VITE_KEYCLOAK_URL
RUN npm run build

FROM nginx:stable-alpine AS production-stage
COPY --from=build-stage /app/dist /usr/share/nginx/html
COPY ./nginx.conf /etc/nginx/nginx.conf
EXPOSE 80
CMD ["nginx", "-g", "daemon off;"]
