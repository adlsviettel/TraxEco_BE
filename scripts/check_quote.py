with open('d:/TSI/TestClaudeCode/TraxEco_BE/scripts/final_SP.sql', 'r', encoding='utf-8') as f:
    text = f.read()

# Let's check for KiA or any 'm or odd quotes
lines = text.split('\n')
for idx, line in enumerate(lines):
    if "Ki" in line and "'" in line:
        print(f"Line {idx+1}: {repr(line)}")
