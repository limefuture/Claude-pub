import subprocess,re,time,base64,os,sys,hashlib
def sh(c,check=True,b=False):
    p=subprocess.run(c,shell=True,capture_output=True)
    if check and p.returncode: print('CMD FAIL',c,p.stdout[-500:],p.stderr[-800:])
    return p.stdout if b else p.stdout.decode(errors='replace')
A=lambda c,**k: sh("adb shell '"+c+"'",**k)
def dump():
    for _ in range(5):
        A('uiautomator dump /sdcard/u.xml >/dev/null 2>&1',check=False); x=A('cat /sdcard/u.xml',check=False)
        if '<node' in x: break
        time.sleep(1)
    out={}
    for n in re.findall(r'<node [^>]*>',x):
        g=lambda k:(re.search(k+r'="([^"]*)"',n) or [0,''])[1]
        bb=list(map(int,re.findall(r'\d+',g('bounds'))))
        key=g('resource-id').split('/')[-1]
        out.setdefault(key,(g('text'),bb)); out.setdefault('T:'+g('text'),(g('text'),bb))
    return out
def tap(d,k):
    if k not in d: print('MISSING',k,list(d)); return
    b=d[k][1]; A(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(.8)
def shot(name):
    open('s.png','wb').write(sh('adb exec-out screencap -p',b=True)); sh('ffmpeg -y -v error -i s.png -vf scale=480:-1 -q:v 5 s.jpg')
    print('IMG',name,base64.b64encode(open('s.jpg','rb').read()).decode())
def times(d): return [d.get(k,('?',))[0] for k in('txtStart','txtTotal','txtEnd')]
sh('adb root');time.sleep(3);sh('adb wait-for-device')
A('wm size 1080x2280; wm density 480; settings put global window_animation_scale 0; settings put global transition_animation_scale 0')
print(sh('adb install -r videovago-android/app/build/outputs/apk/release/app-release.apk'))
SRC="-f lavfi -i testsrc2=s=1920x1080:r=30:d=8 -f lavfi -i sine=d=8 -c:a aac -pix_fmt yuv420p -preset veryfast"
sh(f'ffmpeg -y -v error {SRC} -c:v libx264 -g 30 a.mp4')
sh('ffmpeg -y -v error -f lavfi -i testsrc2=s=1920x1080:r=30:d=8 -f lavfi -i sine=d=8 -c:a aac -pix_fmt yuv420p -preset ultrafast -c:v libx265 -tag:v hvc1 -x265-params keyint=30:open-gop=0:log-level=error b0.mp4')
sh('ffmpeg -y -v error -display_rotation:v:0 270 -i b0.mp4 -c copy b.mp4')
uid=A('stat -c %u /data/data/hu.videovago').strip()
A('mkdir -p /data/data/hu.videovago/files')
for f in 'ab': sh(f'adb push {f}.mp4 /data/data/hu.videovago/files/')
A(f'chown -R {uid}:{uid} /data/data/hu.videovago/files; restorecon -R /data/data/hu.videovago/files')
def md5(f,vf,extra=''):
    return [l.split(',')[-1].strip() for l in sh(f'ffmpeg -v error -flags unaligned -noautorotate {extra} -i {f} -map 0:v -vf "{vf}" -f framemd5 -').splitlines() if l and l[0]!='#']
def vcl(f):
    hv='hevc' in sh(f'ffprobe -v error -select_streams v -show_entries stream=codec_name -of csv=p=0 {f}')
    b=sh(f'ffmpeg -v error -i {f} -map 0:v -c copy -bsf:v {"hevc" if hv else "h264"}_mp4toannexb -f {"hevc" if hv else "h264"} -',b=True)
    r=[]
    for n in b.split(b'\0\0\1')[1:]:
        t=(n[0]>>1)&63 if hv else n[0]&31
        if (t<32 if hv else 1<=t<=5): r.append(hashlib.md5(n.rstrip(b'\0')).hexdigest())
    return r
def pinch(b):
    dev=None
    for blk in A('getevent -lp').split('add device')[1:]:
        if 'multi_touch_1"' in blk:
            dev=re.search(r'/dev/input/event\d+',blk)[0]; m=int(re.search(r'POSITION_X.*?max (\d+)',blk)[1]); my=int(re.search(r'POSITION_Y.*?max (\d+)',blk)[1]); break
    print('touch',dev,A('getevent -lp | grep name'))
    if not dev: return
    cx=(b[0]+b[2])/2; cy=(b[1]+b[3])/2; L=[]
    e=lambda t,c,v:L.append(f'sendevent {dev} {t} {c} {v}')
    X=lambda x:int(x/1080*m); Y=lambda y:int(y/2280*my)
    for i in range(16):
        d=80+i*18
        for s,x in((0,cx-d),(1,cx+d)):
            e(3,47,s)
            if i==0: e(3,57,s+10)
            e(3,53,X(x)); e(3,54,Y(cy)); e(3,58,50)
        if i==0: e(1,330,1)
        e(0,0,0)
    for s in(0,1): e(3,47,s); e(3,57,4294967295)
    e(1,330,0); e(0,0,0)
    A('\n'.join(L)); time.sleep(1)

D='/data/data/hu.videovago/files/'
sh('ffmpeg -y -v error -f lavfi -i smptebars=s=1920x1080:r=30:d=6 -f lavfi -i sine=f=600:d=6 -c:a aac -pix_fmt yuv420p -c:v libx264 -profile:v main -refs 2 -x264-params cabac=0:keyint=45 a2.mp4')
sh('ffmpeg -y -v error -f lavfi -i testsrc2=s=1280x720:r=25:d=5 -f lavfi -i sine=f=1000:r=48000:d=5 -c:a aac -ac 2 -pix_fmt yuv420p -c:v libx264 -g 25 c0.mp4; ffmpeg -y -v error -display_rotation:v:0 270 -i c0.mp4 -c copy c.mp4')
sh('ffmpeg -y -v error -f lavfi -i testsrc2=s=720x1280:r=30:d=4 -pix_fmt yuv420p -c:v libx265 -tag:v hvc1 -x265-params keyint=30:log-level=error d.mp4')
for n,seed in(('e','testsrc2'),('g','smptebars')): sh(f'ffmpeg -y -v error -f lavfi -i {seed}=s=1280x720:r=30:d=4 -pix_fmt yuv420p -c:v libx265 -tag:v hvc1 -x265-params keyint=30:log-level=error {n}.mp4')
for f in('a2','c','d','e','g'): sh(f'adb push {f}.mp4 {D}')
A(f'chown -R {uid}:{uid} {D}; restorecon -R {D}')
def export(name):
    d=dump(); tap(d,'btnExport'); d2=dump()
    if 'T:Eltérő videók' in d2 or 'T:Nem fűzhető egy fájlba' in d2:
        shot(name+'-ask'); print([v[0] for k,v in d2.items() if k.startswith('T:')])
        k=[k for k in d2 if k.upper()=='T:MENTÉS EGY FÁJLBA']
        if k: tap(d2,k[0])
    for _ in range(45):
        time.sleep(2); d2=dump()
        if 'T:Kész' in d2 or 'T:Hiba a mentéskor' in d2: break
    print([v[0] for k,v in d2.items() if k.startswith('T:')][:6]); shot(name+'-done')
    n=A('ls /sdcard/Movies/Videovago').strip().splitlines()
    if not n: print('NO OUTPUT',A('logcat -d -t 80')[-1500:]); return None
    o=f'out_{name}.mp4'; sh(f'adb pull "/sdcard/Movies/Videovago/{n[0]}" {o}')
    print(sh(f'ffprobe -v error -show_entries stream=codec_name,width,height,nb_frames,duration,sample_rate,channels:stream_side_data=rotation -of compact {o}'))
    print('CRASHES:',A('logcat -d -b crash')[-1800:])
    return o
def begin(args):
    A(f'am force-stop hu.videovago; logcat -c; logcat -b crash -c; rm -f /sdcard/Movies/Videovago/*; am start -W -n hu.videovago/.EditorActivity {args}'); time.sleep(6)
def sub(o,srcs):
    T=vcl(o); S=[h for s in srcs for h in vcl(s)]; it=iter(S); print('COPIED IN ORDER:',all(x in it for x in T),len(T),'of',len(S)); return T,S
def decode(o):
    p=subprocess.run(f'ffmpeg -v warning -i {o} -map 0:v -f framemd5 - | grep -vc ^#',shell=True,capture_output=True,text=True); print('DECODED',p.stdout.strip(),'WARN',p.stderr[-400:])
def tone(o,at):
    import array
    x=array.array('h',sh(f'ffmpeg -v error -ss {at} -t 1 -i {o} -map 0:a -ac 1 -ar 48000 -f s16le -',b=True)); n=sum(1 for i in range(1,len(x)) if (x[i-1]<0)!=(x[i]<0)); return round(n/2*48000/max(1,len(x))),max(x,default=0)
print('===== crop 16:9'); begin(f'-d file://{D}a.mp4 --ez multi false')
d=dump(); tap(d,'btnCrop'); m=dump(); shot('crop-menu'); tap(m,'T:Fekvő (16:9)'); time.sleep(3); shot('crop-169')
b=d['overlay'][1]; H=b[3]-b[1]; W=H*16/9; W=min(W,1080); H=W*9/16; cx=540; cy=(b[1]+b[3])/2
x=int(cx+W*.375); y=int(cy+H*.375); A(f'input swipe {x} {y} {int(x-W*.25)} {int(y-H*.25)} 700; input swipe {int(cx-W*.1)} {int(cy-H*.1)} {int(cx+W*.1)} {int(cy+H*.1)} 700'); time.sleep(1); shot('crop-169-moved')
o=export('crop')
if o:
    w,h=map(int,sh(f'ffprobe -v error -select_streams v -show_entries stream=width,height -of csv=p=0 {o}').strip().split(',')[:2]); sub(o,['a.mp4'])
    raw=lambda p:sh(f'ffmpeg -v error -flags unaligned -i {p} -map 0:v -frames:v 1 -vf format=gray -f rawvideo -',b=True)
    s=raw('a.mp4'); c=raw(o); hit=next(((x,y) for y in range(0,1081-h,2) for x in range(0,1921-w,2) if all(s[(y+r)*1920+x:(y+r)*1920+x+w]==c[r*w:r*w+w] for r in(0,h//2,h-1))),None); print('CROP',w,h,'AT',hit)
    if hit: print('SAME PIXELS',md5(o,'null')==md5('a.mp4',f'crop={w}:{h}:{hit[0]}:{hit[1]}:exact=1'))
def join(*f): begin('--esal join '+','.join(f'file://{D}{x}.mp4' for x in f))
def cut(at):
    d=dump(); b=d['strip'][1]; A(f'input tap {int(b[0]+(b[2]-b[0])*at)} {b[1]+60}'); time.sleep(1.5); tap(d,'btnAdd'); return dump()
def ok():
    d=dump(); k=[k for k in d if k.upper()=='T:KÉSZ']
    print([v[0] for q,v in d.items() if q.startswith('T:')][:14])
    tap(d,k[-1]) if k else None
for name,fs in(('same',('a','a2')),('mixed',('a','c','d')),('turn',('a','a2'))):
    print('=====',name); join(*fs); shot(name+'-list')
    if name=='turn':
        A('uiautomator dump /sdcard/u.xml >/dev/null 2>&1'); x=A('cat /sdcard/u.xml'); bb=re.findall(r'content-desc="Előrébb"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',x)[1]; bb=list(map(int,bb)); A(f'input tap {(bb[0]+bb[2])//2} {(bb[1]+bb[3])//2}'); time.sleep(1.5); shot('turn-list2')
    ok()
    if name!='turn': print('times',times(cut(.45)))
    if name=='turn':
        d=dump(); b=d['strip'][1]; A(f'input tap {b[2]-60} {b[1]+60}'); time.sleep(2); tap(d,'btnRotate'); tap(d,'btnRotate')
    if name=='mixed':
        d=dump(); b=d['strip'][1]; A(f'input tap {b[2]-40} {b[1]+60}'); time.sleep(2); 
    shot(name+'-edit'); 
    if name=='same':
        d=dump(); tap(d,'btnPlay'); time.sleep(12); shot('same-play'); print('played',dump().get('txtPos')); 
    o=export(name)
    if o:
        T,S=sub(o,[f+'.mp4' for f in (fs[::-1] if name=='turn' else fs)]); decode(o)
        L=float(sh(f'ffprobe -v error -show_entries format=duration -of csv=p=0 {o}'))
        if 1: print('TONES',[tone(o,t+.2) for t in range(0,int(L)-1)])
        sh(f'ffmpeg -y -v error -i {o} -vf "fps=1,scale=160:-1,tile=9x2" -frames:v 1 sheet.png; ffmpeg -y -v error -i sheet.png -q:v 4 sheet.jpg'); print('IMG',name+'-sheet',base64.b64encode(open('sheet.jpg','rb').read()).decode())
        print('REPLAY'); sh(f'adb push {o} {D}o.mp4'); A(f'chown {uid}:{uid} {D}o.mp4; restorecon {D}o.mp4'); begin(f'-d file://{D}o.mp4 --ez multi true'); shot(name+'-reopened')
