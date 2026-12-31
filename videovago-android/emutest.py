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

def show(f,name,multi='true'):
    sh(f'adb push {f} /data/data/hu.videovago/files/o.mp4')
    A(f'am force-stop hu.videovago; logcat -c; chown {uid}:{uid} /data/data/hu.videovago/files/o.mp4; restorecon -R /data/data/hu.videovago/files; am start -W -n hu.videovago/.EditorActivity -d file:///data/data/hu.videovago/files/o.mp4 --ez multi {multi}'); time.sleep(5); shot(name)
    print(name,sorted(set(re.findall(r'c2\.[a-z0-9.]+(?:avc|h264|hevc)[a-z0-9.]*',A('logcat -d')))))
for hv in(0,1):
    n='h265' if hv else 'h264'; src='b0.mp4' if hv else 'a.mp4'
    for l in(0,578,1312):
        bsf=f'hevc_mp4toannexb,hevc_metadata=crop_left={l}:crop_right={1312-l}:crop_top=0:crop_bottom=0' if hv else f'h264_mp4toannexb,h264_metadata=crop_left={l}:crop_right={1312-l}:crop_top=0:crop_bottom=8'
        sh(f'ffmpeg -y -v error -i {src} -map 0:v -c copy -bsf:v {bsf} t.{n}; ffmpeg -y -v error -r 30 -i t.{n} -c copy -tag:v {"hvc1" if hv else "avc1"} r.mp4')
        print(sh('ffprobe -v error -show_entries stream=width,height -of csv r.mp4').strip()); show('r.mp4',f'ref-{n}-{l}')
show('a.mp4','full'); b=dump()['overlay'][1]; pinch(b); shot('z1')
blk=[x for x in A('getevent -lp').split('add device')[1:] if 'multi_touch_1"' in x][0]; dev=re.search(r'/dev/input/event\d+',blk)[0]
m=int(re.search(r'POSITION_X.*?max (\d+)',blk)[1])
one=lambda i:[f'sendevent {dev} {t} {c} {v}' for t,c,v in((3,47,0),(3,57,i),(3,53,m//2),(3,54,int((b[1]+b[3])/2/2280*m)),(1,330,1),(0,0,0),(3,57,4294967295),(1,330,0),(0,0,0))]
A('\n'.join(one(50)+['sleep 0.08']+one(51))); time.sleep(1); shot('z2-doubletap')
