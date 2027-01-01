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
A('wm size 1080x1920; wm density 480; settings put global window_animation_scale 0; settings put global transition_animation_scale 0')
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

JIT=",settb=1/90000,setpts=PTS+floor(random(1)*900)[v]"
def mkj(n,o): sh(f'ffmpeg -y -v error -f lavfi -i color=c=navy:s=640x360:r=60:d=8 -f lavfi -i color=c=yellow:s=640x120:r=60:d=8 -f lavfi -i sine=d=8:r=48000 -filter_complex "[0][1]overlay=x=-640+80*t:y=120{JIT}" -map "[v]" -map 2 -fps_mode passthrough -enc_time_base 1/90000 -video_track_timescale 90000 -c:a aac -pix_fmt yuv420p {o} {n}.mp4')
mkj('jnob','-c:v libx264 -bf 0 -g 60 -keyint_min 60'); mkj('jb1','-c:v libx264 -bf 1 -b_strategy 0 -g 60 -keyint_min 60'); mkj('jb3','-c:v libx264 -bf 3 -b_strategy 0 -x264-params b-pyramid=normal -g 60 -keyint_min 60'); mkj('jhevc','-c:v libx265 -tag:v hvc1 -x265-params bframes=3:b-adapt=0:keyint=60:min-keyint=60:open-gop=0:scenecut=0:log-level=error')
CLIPS=('jnob','jb3','jhevc','again')
def exo(f):
    """what an edit-list aware player that restarts at a sync sample would drop"""
    b=open(f,'rb').read(); out=[]; walk(b,0,len(b),'',out); T=[]
    for p_,d in out:
        t=p_.split('/')[-1]; I=struct.unpack('>%di'%(len(d)//4),d[:len(d)//4*4])
        if t=='tkhd': T.append({})
        elif t in('elst','stts','ctts','stss','mdhd','mvhd'): (T[-1] if T and t!='mvhd' else T.append({}) or T[-1])[t]=I
    for k in T:
        if 'stss' not in k: continue
        dts=[];x=0
        for n,dl in zip(k['stts'][2::2],k['stts'][3::2]):
            for _ in range(n): dts.append(x); x+=dl
        ct=[]
        for n,o in zip(k.get('ctts',())[2::2],k.get('ctts',())[3::2]): ct+=[o]*n
        pts=[a+b for a,b in zip(dts,ct or [0]*len(dts))]; sync=set(k['stss'][2:])
        print('   SIM first dts',dts[:8],'pts',pts[:8],'min pts',min(pts),'elst',k.get('elst'),'sync',sorted(sync))
        import bisect
        for m in k.get('elst',())[3::3]:
            if m<0: continue
            lo,hi=0,len(pts)-1; r=-1
            while lo<=hi:
                q=(lo+hi)//2
                if pts[q]<m: lo=q+1
                elif pts[q]>m: hi=q-1
                else: r=q; break
            st=max(0,r if r>=0 else hi)
            s2=st
            while s2<len(pts) and s2+1 not in sync: s2+=1
            print('   SIM start index',st,'-> first sync',s2,'of',len(pts),'*** DROPS START' if s2 else 'ok')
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
        row=r[y*1080*3:(y+1)*1080*3]; best=max(best,sum(1 for x in range(0,1080) if row[x*3]>100 and row[x*3+1]>100 and row[x*3+2]<70))
    return round(best/1080*8,2)
def play(f,name):
    sh(f'adb push {f} /sdcard/DCIM/{name}.mp4'); A(f'am force-stop {G}; logcat -c; content call --uri content://media --method scan_file --arg /sdcard/DCIM/{name}.mp4 >/dev/null'); time.sleep(1)
    A(f'am start -W -n {G}/.activities.VideoPlayerActivity -a android.intent.action.VIEW -d file:///sdcard/DCIM/{name}.mp4 -t video/mp4',check=False)
    time.sleep(1.5); first=bar(name+'-0'); d=dump(); q=[k for k in d if 'play_pause' in k]; tap(d,q[0]) if q else print('NO PLAY BUTTON',list(d)[:40])
    print('  OPENED AT',first)
    pos=[]
    for k in range(4): pos.append((round(time.time()%100,1),bar(name+'-x')))
    print('  GALLERY shows source second:',pos); print('   ',[l for l in A('logcat -d').splitlines() if re.search('ExoPlayer|AtomParsers|Mp4',l)][-4:])
    print('   focus',A('dumpsys activity activities | grep -m1 ResumedActivity').strip()[-70:])

def spoil(src,dst,add):
    b=bytearray(open(src,'rb').read()); i=b.index(b'elst'); n=struct.unpack('>I',b[i+8:i+12])[0]; at=i+12+12*(n-1)+4
    m=struct.unpack('>i',b[at:at+4])[0]; b[at:at+4]=struct.pack('>i',m+add); open(dst,'wb').write(b); print('media time',m,'->',m+add)

F=lambda x:[l.split(',')[-1].strip() for l in sh(f'ffmpeg -v error -i {x} -map 0:v -fps_mode passthrough -f framemd5 -').splitlines() if l[:1]!='#']
def nosync(src,dst):
    b=bytearray(open(src,'rb').read()); i=b.index(b'stss'); print('stss',struct.unpack('>3I',b[i+4:i+16])); b[i+12:i+16]=struct.pack('>I',2); open(dst,'wb').write(b)
def dedit(src,dst):
    b=bytearray(open(src,'rb').read()); i=b.index(b'edts'); b[i:i+4]=b'free'; open(dst,'wb').write(b)
spoil('jb3.mp4','bad_several.mp4',9000); sh('ffmpeg -y -v error -i jb3.mp4 -c copy -t 0.9 one.mp4'); spoil('one.mp4','bad_one.mp4',9000); nosync('jb3.mp4','bad_sync.mp4'); dedit('jnob.mp4','clean.mp4')
N=('bad_several','bad_one','bad_sync','clean')
A('mkdir -p /sdcard/DCIM/Rossz')
for f in N: sh(f'adb push {f}.mp4 /sdcard/DCIM/Rossz/'); A(f'content call --uri content://media --method scan_file --arg /sdcard/DCIM/Rossz/{f}.mp4 >/dev/null')
H=sh('md5sum bad_*.mp4 clean.mp4')
A('am start -W -n hu.videovago/.MainActivity'); time.sleep(3); d=dump(); shot('main')
if 'tileRepair' not in d: print('NOT VISIBLE'); 
tap(d,'tileRepair'); d=dump(); shot('intro'); tap(d,[k for k in d if k.upper()=='T:VIDEÓK KIVÁLASZTÁSA'][0]); time.sleep(4)
def cells(d): return {n:d[k] for n in N for k in d if k.startswith('T:') and n in k}
d=dump(); c=cells(d); print('picker',list(c)); shot('picker')
if len(c)<4: A('input swipe 540 1500 540 900 400'); time.sleep(1); d=dump(); c=cells(d); print('scrolled',list(c)); shot('picker2')
v=list(c.values())
for q,(t,b) in enumerate(v):
    x,y=(b[0]+b[2])//2,(b[1]+b[3])//2; A(f'input swipe {x} {y} {x} {y} 900' if q==0 else f'input tap {x} {y}'); time.sleep(.8)
shot('selected'); d=dump(); k=[k for k in d if k.upper() in('T:OPEN','T:SELECT','T:MEGNYITÁS') or k=='action_menu_select']; print('confirm',k); tap(d,k[0]); time.sleep(4)
d=dump(); print([x[0] for q,x in d.items() if q.startswith('T:')]); shot('done')
tap(d,[k for k in d if k.upper()=='T:OK'][0]) if [k for k in d if k.upper()=='T:OK'] else None
print(A('logcat -d -s Videovago')); print('UNTOUCHED',[l for l in A('md5sum /sdcard/DCIM/Rossz/*').split() if '/' not in l and l in H].__len__())
fs=A('ls /sdcard/Movies/Videovago').split(); print(fs)
for n in fs:
    sh(f'adb pull /sdcard/Movies/Videovago/{n} {n}'); src=n.replace('_javitott',''); S=F({'bad_several.mp4':'jb3.mp4','bad_one.mp4':'one.mp4','bad_sync.mp4':'jb3.mp4'}.get(src,src)); T=F(n); print(n,'pictures',len(T),'identical to the healthy video',S==T,'size same',os.path.getsize(n)==os.path.getsize(src)); play(n,n[:-4])
print('CRASHES:',A('logcat -d -b crash')[-1500:])
