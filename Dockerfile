FROM eclipse-temurin:17-jdk-alpine

WORKDIR /app

COPY src ./src
COPY web ./web

RUN mkdir -p out data && \
    javac -encoding UTF-8 -d out \
      src/Main.java \
      src/model/Expense.java \
      src/util/SimpleJson.java \
      src/storage/ExpenseStorage.java \
      src/service/ExpenseService.java \
      src/server/ExpenseServer.java

EXPOSE 8080

CMD ["sh", "-c", "java -cp out Main ${PORT:-8080}"]
