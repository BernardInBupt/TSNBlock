import json
file_path = 'mnt/data/output1.json'

# 假设 'data.json' 是你的文件名
with open(file_path, 'r') as file:
    data = json.load(file)
    print(data)
    print(data['NodeNumber: 10The 1'][0])

