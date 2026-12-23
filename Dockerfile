# Dựng: docker build -t contriblens .
# Chạy: xem mục "Chạy bằng Docker" trong README.md
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY . .
RUN mvn -B -q package -DskipTests -pl cli -am

FROM eclipse-temurin:21-jre
RUN apt-get update && apt-get install -y --no-install-recommends git && rm -rf /var/lib/apt/lists/*
COPY --from=build /src/cli/target/contriblens.jar /app/contriblens.jar
WORKDIR /work
USER 1000:1000
# user.home ở /tmp để ghi được bộ nhớ đệm dù chạy bằng tài khoản nào (--user).
ENTRYPOINT ["java", "-Duser.home=/tmp", "-jar", "/app/contriblens.jar"]
