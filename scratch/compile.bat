@echo off
set "JAVA_HOME=C:\Program Files\Java\jdk-21"
set "PATH=C:\Program Files\Java\jdk-21\bin;%PATH%"
cd /d "d:\TSI\TestClaudeCode\TraxEco_BE"
"D:\TSI\TestClaudeCode\TraxEco_BE\apache-maven-3.9.6\bin\mvn.cmd" compile -DskipTests
