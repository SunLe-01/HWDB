FROM node:24-alpine

WORKDIR /app
COPY server.mjs ./server.mjs
COPY control.mjs ./control.mjs
USER node
EXPOSE 8082
CMD ["node", "server.mjs"]
