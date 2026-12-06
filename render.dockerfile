FROM eclipse-temurin:27-alpine AS builder

WORKDIR /app

COPY --from=mwader/static-ffmpeg:9.1 /ff* /usr/bin/

COPY . .
# Skip the test suite to keep the build fast on Render
RUN ./gradlew installDist -x test --no-daemon

FROM alpine:3.24.4

# busybox-extras provides a tiny HTTP server so Render and UptimeRobot get a response
RUN apk add --no-cache busybox-extras && mkdir -p /www && echo "Stickerify is running" > /www/index.html

COPY --from=builder /usr/bin/ff* /usr/bin/
COPY --from=builder /app/build/install/Stickerify/ .

ENV OTEL_SDK_DISABLED=true
ENV OTEL_METRICS_EXPORTER=none
ENV OTEL_LOGS_EXPORTER=none
ENV OTEL_JAVAAGENT_LOGGING=none
# Free plan has 512 MB of RAM, so convert fewer files at once
ENV CONCURRENT_PROCESSES=2

# Start the health-check page in the background, then run the bot in the foreground.
# If the bot crashes the container exits and Render restarts it.
CMD ["sh", "-c", "httpd -p ${PORT:-10000} -h /www && exec ./bin/Stickerify"]
