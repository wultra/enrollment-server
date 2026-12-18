FROM ghcr.io/wultra/wultra-base-images:jre-semeru-25_9@sha256:8da0b6397160638a1f2b8ff53b87493f5facf93f2a3f83b7f825710d1f90273f

# Prepare environment variables
ENV LOGBACK_CONF=/opt/logback/conf \
    APP_PATH="/app/enrollment-server-onboarding.war" \
    CONTEXT_PATH="/enrollment-server-onboarding"

# Deploy and run applications
COPY ./enrollment-server-onboarding/target/enrollment-server-onboarding*.war "${APP_PATH}"

COPY enrollment-server-onboarding/docker/conf/logback/* $LOGBACK_CONF/