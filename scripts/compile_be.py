import os, glob, subprocess

m2 = os.path.expanduser('~/.m2/repository')
jars = glob.glob(os.path.join(m2, '**', '*.jar'), recursive=True)
cp = ';'.join(jars) + ';d:/TSI/TestClaudeCode/TraxEco_BE/target/classes'

args_file = 'd:/TSI/TestClaudeCode/TraxEco_BE/scripts/javac_args.txt'
with open(args_file, 'w', encoding='utf-8') as f:
    f.write('-cp\n')
    f.write(cp + '\n')
    f.write('-d\n')
    f.write('d:/TSI/TestClaudeCode/TraxEco_BE/target/classes\n')
    f.write('d:/TSI/TestClaudeCode/TraxEco_BE/src/main/java/com/trax/eco/service/InswErpService.java\n')

print(f'Wrote args file with {len(jars)} jars.')
res = subprocess.run(['javac', f'@{args_file}'], capture_output=True, text=True)
print('Return code:', res.returncode)
if res.stdout:
    print('STDOUT:', res.stdout)
if res.stderr:
    print('STDERR:', res.stderr)
