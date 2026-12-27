FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -q dependency:go-offline
COPY src src
RUN mvn -q package

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 app && mkdir /data && chown app /data
COPY --from=build /src/target/app /app
USER app
ENV HOST=0.0.0.0 PORT=8080 DATA_DIR=/data TRUST_PROXY=1
VOLUME /data
HEALTHCHECK CMD bash -c 'exec 3<>/dev/tcp/127.0.0.1/8080 && printf "GET /health HTTP/1.0\r\n\r\n" >&3 && grep -q "200 OK" <&3'
ENTRYPOINT ["java", "-Xmx256m", "-jar", "/app/jobhunt-server.jar"]
