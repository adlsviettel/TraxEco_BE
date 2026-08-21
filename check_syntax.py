import sys
import javalang

try:
    with open('d:/TSI/TestClaudeCode/TraxEco_BE/src/main/java/com/trax/eco/service/CooService.java', 'r', encoding='utf-8') as f:
        code = f.read()
    tree = javalang.parse.parse(code)
    print("Syntax is OK!")
except Exception as e:
    print("Syntax Error:", e)
