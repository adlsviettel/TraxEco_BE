import os

file_path = r'd:\TSI\TestClaudeCode\TraxEco_BE\src\main\java\com\trax\eco\service\CooService.java'

with open(file_path, 'r', encoding='utf-8') as f:
    content = f.read()

# Fix mangled characters
content = content.replace('Sá»‘ hÃ³a Ä‘Æ¡n', 'Số hóa đơn')
content = content.replace('Sá»‘ TK', 'Số TK')
content = content.replace('Xuáº¥t xá»©', 'Xuất xứ')

with open(file_path, 'w', encoding='utf-8') as f:
    f.write(content)

print("Fixed UTF-8 issues.")
