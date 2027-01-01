import subprocess,re,struct,sys,glob
def sh(c):
    p=subprocess.run(c,shell=True,capture_output=True); return p.stdout.decode(errors='replace'),p.stderr.decode(errors='replace')
CP='app/build/tmp/kotlin-classes/release:'+sys.argv[1]
def units(b): return [(m.end(),b[m.end()]&31) for m in re.finditer(b'\0\0\1',b)]
def md5(f,o=''):
    a,e=sh(f'ffmpeg -v warning -err_detect explode {o} -i {f} -map 0:v -fps_mode passthrough -f framemd5 -'); return [l.split(',')[-1].strip() for l in a.splitlines() if l[:1]!='#'],e
X='-x264-params '
V={'cabac bf1':('yuv420p','-bf 1 -b_strategy 0 '+X+'open-gop=1'),
'cavlc bf1':('yuv420p','-bf 1 -b_strategy 0 '+X+'open-gop=1:cabac=0'),
'bf3 pyramid':('yuv420p','-bf 3 -b_strategy 0 '+X+'open-gop=1:b-pyramid=normal:ref=4'),
'bf3 strict':('yuv420p','-bf 3 -b_strategy 0 '+X+'open-gop=1:b-pyramid=strict:ref=4'),
'cavlc pyramid':('yuv420p','-bf 3 -b_strategy 0 '+X+'open-gop=1:b-pyramid=normal:ref=4:cabac=0'),
'bf7 adaptive':('yuv420p','-bf 7 -b_strategy 2 '+X+'open-gop=1:b-pyramid=normal:ref=6:weightb=1'),
'slices':('yuv420p','-bf 2 '+X+'open-gop=1:slices=4:ref=3'),
'weightp ref8':('yuv420p','-bf 2 '+X+'open-gop=1:weightp=2:ref=8'),
'mbaff':('yuv420p','-bf 2 -flags +ildct+ilme '+X+'open-gop=1:tff=1:ref=3'),
'fake interlaced':('yuv420p','-bf 2 '+X+'open-gop=1:fake-interlaced=1'),
'aud':('yuv420p','-bf 2 '+X+'open-gop=1:aud=1:nal-hrd=vbr:vbv-maxrate=3000:vbv-bufsize=3000'),
'high10':('yuv420p10le','-bf 2 '+X+'open-gop=1'),
'444':('yuv444p','-bf 2 '+X+'open-gop=1'),
'big':('yuv420p','-bf 2 -crf 8 '+X+'open-gop=1 -s 3840x2160')}
bad=0
for name,(pf,o) in V.items():
    d=3 if name=='big' else 8
    sh(f'rm -f t.mp4 x.h264'); _,e=sh(f'ffmpeg -y -v error -f lavfi -i testsrc2=s=640x360:r=24:d={d} -vf "noise=alls=8:allf=t,fade=in:0:60" -pix_fmt {pf} -c:v libx264 -preset fast -g 24 -keyint_min 24 -sc_threshold 0 {o} t.mp4')
    a,_=sh('ffprobe -v error -show_entries packet=pts,flags -of csv=p=0 t.mp4'); P=[(int(l.split(',')[0]),'K' in l) for l in a.split()]
    sh('ffmpeg -y -v error -i t.mp4 -c copy -bsf:v h264_mp4toannexb -f h264 a.h264')
    sh('ffmpeg -y -v error -i t.mp4 -c copy -f data -map 0:v raw.bin'); raw=open('raw.bin','rb').read()
    a,_=sh('ffprobe -v error -show_entries packet=size -of csv=p=0 t.mp4'); Z=[int(x.strip(',')) for x in a.split()]
    b=open('a.h264','rb').read(); u=units(b); cfg=b''
    for i,(p,t) in enumerate(u):
        end=u[i+1][0]-3 if i+1<len(u) else len(b)
        if t in(7,8) and len([1 for _,q in u[:i] if q==t])==0: cfg+=b'\0\0\0\1'+b[p:end].rstrip(b'\0')
    S=[];at=0
    for z in Z:
        s=raw[at:at+z]; at+=z; q=0; out=b''
        while q<len(s): n=struct.unpack('>I',s[q:q+4])[0]; out+=b'\0\0\0\1'+s[q+4:q+4+n]; q+=4+n
        S.append(out)
    full,_=md5('t.mp4'); order=sorted(p for p,_ in P); keys=[i for i,(p,k) in enumerate(P) if k]
    for kn in (1,len(keys)-2):
        k=keys[kn]; kp=P[k][0]; kept=[i for i in range(k,len(P)) if P[i][0]>=kp]
        openk=5 not in [t for _,t in units(S[k])]
        with open('in.bin','wb') as f:
            f.write(struct.pack('>I',len(cfg))+cfg+struct.pack('>I',len(kept)))
            for i in kept: f.write(struct.pack('>II',int(i==k),len(S[i]))+S[i])
        r,e=sh(f'java -cp {CP} hu.videovago.AvcTest in.bin x.h264')
        got,w=md5('x.h264','-f h264'); want=full[order.index(kp):]
        ok=openk and got==want and not w; bad+=not ok
        print('OK ' if ok else 'BAD',name,'key',kn,'open',openk,'dropped',len(P)-k-len(kept),'pictures',len(got),len(want),'same',sum(x==y for x,y in zip(got,want)),r.strip(),e[:600],w[:300],flush=True)
print('BAD TOTAL',bad)
