FROM node:16 as node
WORKDIR /showit
COPY . .
RUN npm install --production
RUN npm run build

FROM nginx:latest
COPY --from=node /showit/build /usr/share/nginx/html