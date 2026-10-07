with open('d:/TSI/TestClaudeCode/TraxEco_BE/scripts/final_SP.sql', 'r', encoding='utf-8') as f:
    text = f.read()

# Let's inspect Section 3 of final_SP.sql
idx = text.find("ELSE IF LOWER(@Category) = 'machinery'")
idx3 = text.find("IF LOWER(@Category) = 'finished'")
print('Section 3 snippet:')
print(text[idx3:idx3+1000])
