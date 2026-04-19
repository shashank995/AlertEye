
import torch
import torch.nn as nn

class IncidentGNN(nn.Module):
    def __init__(self):
        super().__init__()
        self.net=nn.Sequential(
            nn.Linear(64,128),
            nn.ReLU(),
            nn.Linear(128,4)
        )
    def forward(self,x):
        return self.net(x)
