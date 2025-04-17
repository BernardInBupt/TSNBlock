import matplotlib
import numpy as np
import matplotlib.pyplot as plt
matplotlib.use('TkAgg')  # 需要GUI支持的后端，确保已安装Tkinter

# Define figure and subplots
fig, axs = plt.subplots(1, 3, sharex=True, sharey=True, figsize=(20, 5))
fig.suptitle('Graph of Node Consensus Time Distribution under Different Systems (100 Nodes)', fontsize=16)
fig.subplots_adjust(top=0.90)

# Function to parse data from file
def parse_data(file_path, key_phrase):
    consensus_times = []
    with open(file_path, 'r') as file:
        for line in file:
            if line.startswith(key_phrase):
                consensus_times.append(int(line.strip().split(': ')[-1]))
    return consensus_times

# Read and process data for each system
systems = [
    ('mnt/data/BENodeConsensus1.txt', 'NodeNumber: 100Epoch: 3Consensus Time: ', '(a)BE Traditional'),
    ('mnt/data/DNNodeConsensus1.txt', 'NodeNumber: 100Epoch: 3Consensus Time: ', '(b)CQF DN'),
    ('mnt/data/DNSNodeConsensus1.txt', 'NodeNumber: 100Epoch: 29Consensus Time: ', '(c)STA-PBS')
]

for i, (path, phrase, title) in enumerate(systems):
    times = parse_data(path, phrase)
    axs[i].hist(times, bins=100, orientation='horizontal', color='black')
    axs[i].set_title(title)
    axs[i].set_xlabel('Counts')
    if i == 0:
        axs[i].set_ylabel('Node Consensus Time(\u03bcs)')  # Unicode for microsecond symbol

# Add line and text to third subplot for special annotation
axs[2].axhline(y=171100, color='red', linewidth=2)
# Draw a horizontal line
axs[2].text(s='CD', x=axs[2].get_xlim()[1]*1.05, y=171100, color='red', verticalalignment='top', horizontalalignment='right')


# Enable grid for all subplots
for ax in axs:
    ax.grid(True)

# Display the plot
plt.show(block = True)
