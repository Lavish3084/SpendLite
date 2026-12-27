@echo off
title SpendLite - Java Expense Tracker
echo Compiling SpendLite (Java 17)...

if not exist out mkdir out

javac -encoding UTF-8 -d out src\Main.java src\model\Expense.java src\util\SimpleJson.java src\storage\ExpenseStorage.java src\service\ExpenseService.java src\server\ExpenseServer.java

if errorlevel 1 (
    echo.
    echo [ERROR] Compilation failed. Make sure JDK 17+ is installed and in your PATH.
    pause
    exit /b 1
)

echo Compilation successful! Starting server...
echo.
java -cp out Main
pause
