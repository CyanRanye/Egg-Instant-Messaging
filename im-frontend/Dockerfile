# ============================================================
# im-frontend: EIM Web 前端(Vue3 + Vite 构建产物 + Nginx 托管)
# 上下文: im-frontend 目录
# ============================================================
FROM node:22-alpine AS builder
WORKDIR /app
COPY package*.json ./
RUN npm install --registry=https://registry.npmmirror.com || npm install
COPY . .
RUN npm run build

FROM nginx:stable-alpine
COPY --from=builder /app/dist /usr/share/nginx/html
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY blacklist.conf /etc/nginx/blacklist.conf
EXPOSE 8443 80
CMD ["nginx", "-g", "daemon off;"]