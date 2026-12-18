FROM public.ecr.aws/docker/library/eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN mkdir -p data && chown 10001:10001 data
COPY target/sales-report-agent.jar app.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
