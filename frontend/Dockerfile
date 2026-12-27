FROM node:20-alpine AS build-stage
WORKDIR /app
COPY package*.json ./
RUN npm ci
COPY . .
# Finance's address and the finance app's, baked into the bundle. Unless both are given, the farm app keeps the money.
ARG VITE_FINANCE_URL
ARG VITE_FINANCE_APP_URL
RUN npm run api:generate && npm run build

FROM nginx:stable-alpine AS production-stage
COPY --from=build-stage /app/dist /usr/share/nginx/html
COPY ./nginx.conf /etc/nginx/nginx.conf
EXPOSE 80
CMD ["nginx", "-g", "daemon off;"]
