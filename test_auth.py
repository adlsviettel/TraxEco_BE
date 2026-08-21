import urllib.request
import json

data = json.dumps({"username": "04819", "password": "1"}).encode('utf-8')
req = urllib.request.Request('http://localhost:8100/api/auth/login', data=data, headers={'Content-Type': 'application/json'})
res = urllib.request.urlopen(req)
token = json.loads(res.read().decode())['data']['token']

req2 = urllib.request.Request('http://localhost:8100/api/clinic/medicine?factory=F2', headers={'Authorization': 'Bearer ' + token})
res2 = urllib.request.urlopen(req2)
data = res2.read().decode('utf-8')
print('Length:', len(data))
with open('medicines_auth.json', 'w', encoding='utf-8') as f:
    f.write(data)
