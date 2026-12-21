"""Generate Chordly's original 24-second website preview. Requires numpy and ffmpeg."""
import subprocess, numpy as np
rate=44100
arr=np.zeros(24*rate)
def note(midi,start,span,level,decay,attack=.014):
    off=round(start*rate)
    t=np.arange(round(span*rate))/rate
    phase=2*np.pi*440*2**((midi-69)/12)*t
    wave=(np.sin(phase)+.18*np.sin(phase*2.001)+.08*np.sin(phase*3.002))
    env=np.minimum(t/attack,1)*np.minimum((span-t)/.15,1)*np.exp(-t*decay)
    arr[off:off+len(t)]+=level*(wave*env)[:len(arr)-off]
for i,chord in enumerate([(41,57,60,64,67),(45,55,59,60,64),(38,53,57,60,64),(43,53,57,62,67),(41,57,60,64,69),(40,55,59,62,67),(38,53,57,60,64),(36,52,55,59,62)]):
    for j,n in enumerate(chord):note(n,i*3+.04*j,4,.24 if not j else .12,.63,.1)
    for j,n in enumerate([chord[2],chord[4],chord[3],chord[1]]):note(n+12,3*i+[.375,1.125,1.5,2.25][j],2.2,.1,2.2)
for delay,vol in [(375,.19),(750,.12),(1125,.09)]:
    d=int(delay*rate/1000)
    arr[d:]+=vol*arr[:-d]
arr[-2*rate:]*=np.linspace(1,0,2*rate)
subprocess.run(['ffmpeg','-loglevel','error','-y','-f','f32le','-ar','44100','-ac','1','-i','-','-b:a','96k','web/drift.mp3'],input=(arr/np.max(abs(arr))*.83).astype('<f4').tobytes(),check=True)
