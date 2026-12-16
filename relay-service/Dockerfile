FROM node:20-alpine

WORKDIR /app
COPY package.json ./
RUN npm install --omit=dev
COPY tsconfig.json ./
COPY src ./src
RUN npm install --save-dev typescript @types/node && npm run build && npm prune --omit=dev

ENV PORT=8080
ENV RELAY_CACHE_DIR=/var/cache/telegrive-relay
RUN mkdir -p /var/cache/telegrive-relay

EXPOSE 8080
CMD ["node", "dist/index.js"]
