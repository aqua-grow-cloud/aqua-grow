FROM node:20-alpine AS build-stage
WORKDIR /app
COPY package*.json ./
RUN npm ci
COPY . .
# The warehouse's public address, baked into the bundle. Without it the UI calls http://localhost:8092.
ARG VITE_WAREHOUSE_URL
ARG VITE_KEYCLOAK_URL
RUN npm run build

FROM nginx:stable-alpine AS production-stage
COPY --from=build-stage /app/dist /usr/share/nginx/html
COPY ./nginx.conf /etc/nginx/nginx.conf
EXPOSE 80
CMD ["nginx", "-g", "daemon off;"]
