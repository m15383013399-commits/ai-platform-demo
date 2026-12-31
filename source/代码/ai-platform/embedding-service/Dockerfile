# 本地免费向量化 + 重排服务：OpenAI 兼容 /v1/embeddings（默认 bge-small-zh-v1.5，512 维，量化 ONNX 约 24MB）
# 与 /v1/rerank（默认 bge-reranker-base 交叉编码精排，量化 ONNX 约 279MB）。
# 默认基础镜像 node:20-bookworm-slim（Debian / glibc）；模型首次启动从 hf-mirror.com 下载并缓存到挂卷 MODEL_DIR。
# 网络受限时可用 --build-arg BASE_IMAGE=<已有 glibc 且带 node 的镜像> 覆盖基础镜像。
ARG BASE_IMAGE=node:20-bookworm-slim
FROM ${BASE_IMAGE}

WORKDIR /app
COPY package.json ./
# sharp 走 0.33.5（二进制以 npm 包形式随 optionalDependencies 分发），避免安装脚本访问 GitHub
RUN npm config set registry https://registry.npmmirror.com \
    && npm install --omit=dev --ignore-scripts \
    && npm cache clean --force

COPY server.mjs ./

ENV PORT=8090 \
    MODEL_ID=Xenova/bge-small-zh-v1.5 \
    MODEL_NAME=bge-small-zh-v1.5 \
    MODEL_DIR=/app/models \
    HF_ENDPOINT=https://hf-mirror.com \
    RERANK_ENABLED=true \
    RERANK_MODEL_ID=Xenova/bge-reranker-base \
    RERANK_MODEL_NAME=bge-reranker-base \
    RERANK_PRELOAD=true \
    RERANK_MAX_LENGTH=512 \
    RERANK_BATCH_SIZE=8

EXPOSE 8090
CMD ["node", "server.mjs"]
