with open('d:/TSI/TestClaudeCode/TraxEco_BE/scripts/live_SP.sql', 'r', encoding='utf-8') as f:
    lines = f.readlines()

for i, l in enumerate(lines):
    if 'AS batchNumber' in l:
        print(f'Line {i+1}: {repr(l)}')
