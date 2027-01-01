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

import json,urllib.request,struct,zlib
G='com.simplemobiletools.gallery.pro'; D='/data/data/hu.videovago/files/'
b=urllib.request.urlopen('https://github.com/SimpleMobileTools/Simple-Gallery/releases/download/6.28.1/gallery-396-proprietary-release.apk',timeout=90).read()
open('g.apk','wb').write(b); print(sh('adb install -r g.apk'))
for q in('READ_MEDIA_VIDEO','READ_MEDIA_IMAGES','READ_EXTERNAL_STORAGE','WRITE_EXTERNAL_STORAGE','POST_NOTIFICATIONS'): sh(f"adb shell pm grant {G} android.permission.{q}",check=False)
A(f'appops set {G} MANAGE_EXTERNAL_STORAGE allow',check=False)
# the picture shows the elapsed time as a growing bar: position is readable from a screenshot
V="-f lavfi -i color=c=navy:s=640x360:r={r}:d=8 -f lavfi -i color=c=yellow:s=640x120:r={r}:d=8 -f lavfi -i sine=d=8:r=48000 -filter_complex [0][1]overlay=x=-640+80*t:y=120[v] -map [v] -map 2 -c:a aac -pix_fmt yuv420p"
def mk(n,r,o): sh(f"ffmpeg -y -v error {V.format(r=r).replace('[0][1]overlay=x=-640+80*t:y=120[v]',chr(34)+'[0][1]overlay=x=-640+80*t:y=120[v]'+chr(34)).replace('-map [v]','-map '+chr(34)+'[v]'+chr(34))} {o} {n}.mp4")
mk('nob','30','-c:v libx264 -bf 0 -g 60'); mk('bf','30','-c:v libx264 -bf 2 -g 60 -keyint_min 60'); mk('ntsc','30000/1001','-c:v libx264 -bf 0 -g 60'); mk('hevc','30','-c:v libx265 -tag:v hvc1 -x265-params bframes=0:keyint=60:log-level=error'); mk('hbf','30','-c:v libx265 -tag:v hvc1 -x265-params bframes=3:keyint=60:open-gop=0:log-level=error')
def walk(b,o,e,path,out):
    while o+8<=e:
        n,t=struct.unpack('>I4s',b[o:o+8]); t=t.decode('latin1'); h=8
        if n==1: n=struct.unpack('>Q',b[o+8:o+16])[0]; h=16
        if n<8: break
        if t in('moov','trak','mdia','minf','stbl','edts'): walk(b,o+h,o+n,path+'/'+t,out)
        else: out.append((path+'/'+t,b[o+h:o+n]))
        o+=n
def boxes(f):
    b=open(f,'rb').read(); out=[]; walk(b,0,len(b),'',out)
    for p_,d in out:
        t=p_.split('/')[-1]; I=lambda k:list(struct.unpack('>%di'%(min(len(d)//4,k)),d[:4*min(len(d)//4,k)]))
        if t in('elst','stts','ctts','stss'): print('   ',p_,'v',d[0],I(26)[1:])
        elif t in('mvhd','mdhd'): print('   ',p_,'scale/dur',I(5)[3:])
        elif t=='hdlr': print('   ',p_,d[8:12])
uid=A('stat -c %u /data/data/hu.videovago').strip(); A(f'mkdir -p {D}')
def bar(name):
    shot(name); sh('ffmpeg -y -v error -i s.png -f rawvideo -pix_fmt rgb24 s.raw'); r=open('s.raw','rb').read(); y=1140-0
    best=0
    for y in range(900,1400,20):
        row=r[y*1080*3:(y+1)*1080*3]; best=max(best,sum(1 for x in range(0,1080) if row[x*3]>180 and row[x*3+1]>180 and row[x*3+2]<110))
    return round(best/1080*8,2)
def play(f,name):
    sh(f'adb push {f} /sdcard/DCIM/{name}.mp4'); A(f'am force-stop {G}; logcat -c; content call --uri content://media --method scan_file --arg /sdcard/DCIM/{name}.mp4 >/dev/null'); time.sleep(1)
    A(f'am start -W -n {G}/.activities.VideoPlayerActivity -a android.intent.action.VIEW -d file:///sdcard/DCIM/{name}.mp4 -t video/mp4',check=False)
    pos=[]
    for k in range(4): pos.append((round(time.time()%100,1),bar(f'{name}-{k}' if k in(0,1) else name+'-x')))
    print('  GALLERY shows source second:',pos); print('   ',[l for l in A('logcat -d').splitlines() if re.search('ExoPlayer|AtomParsers|Mp4',l)][-4:])
    print('   focus',A('dumpsys activity activities | grep -m1 ResumedActivity').strip()[-70:])
for f in('nob','bf','ntsc','hevc','hbf'):
    print('=====',f); sh(f'adb push {f}.mp4 {D}'); A(f'chown -R {uid}:{uid} {D}; restorecon -R {D}; rm -f /sdcard/Movies/Videovago/*; am force-stop hu.videovago; am start -W -n hu.videovago/.EditorActivity -d file://{D}{f}.mp4 --ez multi false'); time.sleep(4)
    d=dump(); tap(d,'btnStartNext'); tap(d,'btnEndPrev'); print(times(dump())); tap(d,'btnExport'); time.sleep(4)
    n=A('ls /sdcard/Movies/Videovago').strip().splitlines()
    if not n: print('NO OUTPUT'); continue
    o=f'out_{f}.mp4'; sh(f'adb pull "/sdcard/Movies/Videovago/{n[0]}" {o}'); boxes(o); print(sh(f'ffprobe -v error -show_entries stream=codec_type,start_time,duration -of compact {o}'))
    play(o,'cut_'+f)
play('bf.mp4','orig_bf')
