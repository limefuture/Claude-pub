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

def mko(n,o): sh(f'ffmpeg -y -v error -f lavfi -i color=c=navy:s=640x360:r=24000/1001:d=8 -f lavfi -i color=c=yellow:s=640x120:r=24000/1001:d=8 -f lavfi -i sine=d=8:r=48000 -filter_complex "[0][1]overlay=x=-640+80*t:y=120,noise=alls=6:allf=t[v]" -map "[v]" -map 2 -c:a aac -pix_fmt yuv420p {o} {n}.mp4')
X='-c:v libx264 -bf 1 -b_strategy 0 -sc_threshold 0 -g 48 -keyint_min 48 -x264-params open-gop=1'
H='-c:v libx265 -tag:v hvc1 -x265-params bframes=1:b-adapt=0:scenecut=0:keyint=48:min-keyint=48:open-gop=1:log-level=error'
def nals(f,hevc):
    sh(f'ffmpeg -y -v error -i {f} -map 0:v -c copy -bsf:v {"hevc" if hevc else "h264"}_mp4toannexb -f {"hevc" if hevc else "h264"} n.bin'); b=open('n.bin','rb').read()
    return [(b[m.end()]>>1&63) if hevc else b[m.end()]&31 for m in re.finditer(b'\0\0\1',b)]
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
    print('  CODEC',set(re.findall(r'c2\.[a-z0-9.]+(?:avc|h264|hevc)[a-z.]*',A('logcat -d'))))
    print('   focus',A('dumpsys activity activities | grep -m1 ResumedActivity').strip()[-70:])



F=lambda x:[l.split(',')[-1].strip() for l in sh(f'ffmpeg -v error -i {x} -map 0:v -fps_mode passthrough -f framemd5 -').splitlines() if l[:1]!='#']
def same(o,parts):
    T=F(o); W=[]
    for src,a,b in parts: W+=F(src)[a:b]
    print('  PICTURES',len(T),'expected',len(W),'identical',T==W,'same',sum(x==y for x,y in zip(T,W)),'IDR',sum(x==5 for x in nals(o,False)),'DECODE',sh(f'ffmpeg -v warning -err_detect explode -i {o} -map 0:v -f null - 2>&1')[:300])
def begin(args): A(f'chown -R {uid}:{uid} {D}; restorecon -R {D}; rm -f /sdcard/Movies/Videovago/*; am force-stop hu.videovago; am start -W -n hu.videovago/.EditorActivity {args}'); time.sleep(4)
def got(o):
    time.sleep(4); n=A('ls /sdcard/Movies/Videovago').strip().splitlines(); print(n); sh(f'adb pull "/sdcard/Movies/Videovago/{n[0]}" {o}') if n else None; return bool(n)
def desc(what,n):
    A('uiautomator dump /sdcard/u.xml >/dev/null 2>&1'); x=A('cat /sdcard/u.xml')
    bb=re.findall(r'content-desc="'+what+r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',x)
    if len(bb)<=n: print('NO',what,len(bb)); return
    b=list(map(int,bb[n])); A(f'input tap {(b[0]+b[2])//2} {(b[1]+b[3])//2}'); time.sleep(1)

# like the user's file: 23.976 fps, IDR every 48 pictures, B-frames, AUD and timing SEI
U='-c:v libx264 -bf 2 -sc_threshold 0 -g 48 -keyint_min 48 -b:v 2M -maxrate 2M -bufsize 4M -x264-params open-gop=0:aud=1:nal-hrd=vbr'
mko('u',U)
def audio(n):
    t=[float(x.split(',')[0]) for x in sh(f'ffprobe -v error -select_streams a -show_entries packet=pts_time -of csv=p=0 {n}').split()]
    v=sorted(float(x.split(',')[0]) for x in sh(f'ffprobe -v error -select_streams v -show_entries packet=pts_time -of csv=p=0 {n}').split())
    print('  VIDEO',len(v),v[:1],v[-1:],'AUDIO',len(t),t[:3],t[-1:],'gaps',[(a,b) for a,b in zip(t,t[1:]) if b-a>.05][:5])

def empty(src,dst):       # a sound track without samples, as MediaMuxer leaves it
    b=open(src,'rb').read()
    def re_(o,e,sound):
        r=b''
        while o<e:
            n,t=struct.unpack('>I4s',b[o:o+8]); d=b[o+8:o+n]
            if t==b'trak': sound=b'soun' in d[:600]
            if t in(b'moov',b'trak',b'mdia',b'minf',b'stbl'): d=re_(o+8,o+n,sound)
            elif sound and t in(b'stts',b'stco',b'stsc'): d=bytes(8)
            elif sound and t==b'stsz': d=bytes(12)
            elif sound and t in(b'edts',b'sgpd',b'sbgp'): o+=n; continue
            r+=struct.pack('>I4s',len(d)+8,t)+d; o+=n
        return r
    o=0
    while b[o+4:o+8]!=b'moov': o+=struct.unpack('>I',b[o:o+4])[0]
    open(dst,'wb').write(b[:o]+re_(o,o+struct.unpack('>I',b[o:o+4])[0],False))
def sound(o,src=None):
    """loudness per half second, and decoder complaints"""
    r=sh(f'ffmpeg -v error -i {o} -map 0:a -ac 1 -ar 8000 -f s16le -',b=True,check=False); v=struct.unpack('<%dh'%(len(r)//2),r)
    print('  LOUD',[max(map(abs,v[k:k+4000])) for k in range(0,len(v)-100,4000)],'DECODE',sh(f'ffmpeg -v warning -err_detect explode -i {o} -map 0:a -f null - 2>&1',check=False)[:200])
print('===== start')
P=os.environ['PART']
if P in('late8','gap','surr','good','made'):
    sh('ffmpeg -y -v error -i u.mp4 -itsoffset 4 -i u.mp4 -map 0:v -map 1:a -c copy -t 8 late4.mp4')
    sh('ffmpeg -y -v error -i u.mp4 -itsoffset 7.8 -i u.mp4 -map 0:v -map 1:a -c copy -t 8 late8.mp4')
    sh("ffmpeg -y -v error -i u.mp4 -map 0 -c copy -bsf:a 'noise=drop=gt(pts\\,96000)*lt(pts\\,240000)' gap.mp4")
    sh('ffmpeg -y -v error -i u.mp4 -itsoffset 4 -i u.mp4 -map 0:v -map 1:a -c:v copy -c:a aac -ac 6 -t 8 surr.mp4'); empty('u.mp4','empty.mp4'); sh('cp u.mp4 good.mp4')
    if P=='made':       # a file really written by version 1.7
        sh('adb uninstall hu.videovago; adb install old.apk'); A(f'mkdir -p {D}'); uid=A('stat -c %u /data/data/hu.videovago').strip()
        sh('cp u.mp4 s_cmaf.mp4'); sh(f'adb push s_cmaf.mp4 {D}'); begin(f'-d file://{D}s_cmaf.mp4 --ez multi false'); tap(dump(),'btnExport'); print('made',got('made.mp4')); boxes('made.mp4')
        print(sh('adb install -r videovago-android/app/build/outputs/apk/release/app-release.apk'))
    for f in(P,):
        print('-----',f); audio(f+'.mp4'); A('rm -f /sdcard/DCIM/*.mp4'+('' if f=='made' else ' /sdcard/Movies/Videovago/*')); play(f+'.mp4','before_'+f)
        A('am force-stop hu.videovago; am start -W -n hu.videovago/.MainActivity'); time.sleep(2); tap(dump(),'tileRepair'); d=dump(); tap(d,[k for k in d if k.upper()=='T:VIDEÓK KIVÁLASZTÁSA'][0]); time.sleep(4)
        d=dump(); q=[k for k in d if k.startswith('T:') and ('s_cmaf_vagott' if f=='made' else 'before_'+f) in k]
        if not q: print('NOT IN PICKER',[k for k in d if k.startswith('T:')]); shot('picker_'+f); continue
        tap(d,q[0]); time.sleep(5); d=dump(); print([x[0] for k,x in d.items() if k.startswith('T:')]); shot('done_'+f)
        n=[x for x in A('ls /sdcard/Movies/Videovago').split() if 'javitott' in x]; print(n)
        if n: sh(f'adb pull /sdcard/Movies/Videovago/{n[0]} rep.mp4'); same('rep.mp4',[('made.mp4' if f=='made' else 'u.mp4',0,None)]); audio('rep.mp4'); sound('rep.mp4'); play('rep.mp4','after_'+f)
elif P=='cut':
    sh('ffmpeg -y -v error -i u.mp4 -c copy -movflags frag_keyframe+empty_moov+default_base_moof s_frag.mp4; ffmpeg -y -v error -i u.mp4 -c copy -movflags cmaf+delay_moov s_cmaf.mp4; ffmpeg -y -v error -i u.mp4 -c copy s_mkv.mkv; ffmpeg -y -v error -i u.mp4 -c copy s_ts.ts; cp u.mp4 s_plain.mp4; ffmpeg -y -v error -i u.mp4 -c copy -movflags frag_keyframe+empty_moov+default_base_moof+global_sidx s_sidx.mp4; ffmpeg -y -v error -i u.mp4 -itsoffset 4 -i u.mp4 -map 0:v -map 1:a -c copy -t 8 s_late.mp4')
    for f,z in(('s_plain.mp4',1),('s_cmaf.mp4',1),('s_plain.mp4',0),('s_cmaf.mp4',0),('s_frag.mp4',0),('s_mkv.mkv',0)):
        print('-----',f); audio(f); sh(f'adb push {f} {D}'); begin(f'-d file://{D}{f} --ez multi false')
        d=dump()
        if not z: tap(d,'btnStartNext')
        if not z and 'plain' not in f and 'ts.ts' not in f and 'late' not in f: tap(d,'btnStartNext')
        print(times(dump())); tap(d,'btnExport'); o='out_'+f.replace('.','_')+'.mp4'
        if got(o): shot('msg_'+f); print(A('logcat -d -s Videovago')[-500:]); sh(f'ffmpeg -v error -i {o} -map 0:a -c copy -f data n.bin -y'); print('BYTES',os.path.getsize('n.bin'),sh(f'ffprobe -v error -select_streams a -show_entries packet=size -of csv=p=0 {o}').split()[:12]); print([x for x in dump() if 'Android' in x]); same(o,[(f,0 if z else 96 if 'cmaf' in f else 48,None)]); audio(o); sound(o); play(o,'c_'+f.replace('.','_'))
        else: shot('fail_'+f); print([x[0] for k,x in dump().items() if k.startswith('T:')])
    print(A('logcat -d -s Videovago')[-900:])
else:
    sh('ffmpeg -y -v error -i u.mp4 -c copy -movflags cmaf+delay_moov s_cmaf.mp4; ffmpeg -y -v error -i u.mp4 -itsoffset 4 -i u.mp4 -map 0:v -map 1:a -c copy -t 8 s_late.mp4')
    print('----- join'); sh(f'adb push s_cmaf.mp4 {D}; adb push s_late.mp4 {D}'); begin(f'--esal join file://{D}s_cmaf.mp4,file://{D}s_late.mp4'); time.sleep(2); shot('join')
    d=dump(); print([x for x in d if 'cmaf' in x]); tap(d,[x for x in d if x.upper()=='T:KÉSZ'][-1]); d=dump(); print(times(d)); tap(d,'btnExport'); time.sleep(3); shot('joinmsg')
    if got('j.mp4'): same('j.mp4',[('s_cmaf.mp4',0,None),('s_late.mp4',0,None)]); audio('j.mp4'); sound('j.mp4'); play('j.mp4','joined')
    else: shot('fail_join'); print([x[0] for k,x in dump().items() if k.startswith('T:')])
print('CRASHES:',A('logcat -d -b crash')[-1500:])
