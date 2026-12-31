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


import json,urllib.request
G='com.simplemobiletools.gallery.pro'
def get(u):
    try: return urllib.request.urlopen(urllib.request.Request(u,headers={'User-Agent':'curl/8'}),timeout=60).read()
    except Exception as e: print('GET',u,e)
ok=False; urls=[]
for r in json.loads(get('https://api.github.com/repos/SimpleMobileTools/Simple-Gallery/releases?per_page=100') or b'[]'):
    urls+=[(r['tag_name']!='6.28.1',a['browser_download_url'],G) for a in r['assets'] if a['name'].endswith('.apk')]
print('SIMPLE',sorted(urls)[:4])
F='org.fossify.gallery'
for v in json.loads(get('https://f-droid.org/api/v1/packages/'+F) or b'{"packages":[]}')['packages'][:3]: urls.append((2,f"https://f-droid.org/repo/{F}_{v['versionCode']}.apk",F))
for _,u,g in sorted(urls,key=lambda t:int(t[0])):
    b=get(u)
    if b: open('g.apk','wb').write(b); out=sh('adb install -r g.apk'); print(u,out); ok='Success' in out
    if ok: G=g; break
for q in('READ_MEDIA_VIDEO','READ_MEDIA_IMAGES','READ_EXTERNAL_STORAGE','WRITE_EXTERNAL_STORAGE','POST_NOTIFICATIONS'): sh(f"adb shell pm grant {G} android.permission.{q}",check=False)
A(f'appops set {G} MANAGE_EXTERNAL_STORAGE allow',check=False)
sh('cp a.mp4 egy.mp4; ffmpeg -y -v error -f lavfi -i smptebars=s=1920x1080:r=30:d=4 -pix_fmt yuv420p -c:v libx264 ketto.mp4')
A('mkdir -p /sdcard/DCIM/Camera')
for f in('egy','ketto'): sh(f'adb push {f}.mp4 /sdcard/DCIM/Camera/'); A(f'content call --uri content://media --method scan_file --arg /sdcard/DCIM/Camera/{f}.mp4 >/dev/null',check=False)
def texts(): d=dump(); print([v[0] for q,v in d.items() if q.startswith('T:')][:30]); return d
A('am start -W -n hu.videovago/.MainActivity'); time.sleep(3); shot('main'); d=dump(); tap(d,'tileJoin'); time.sleep(4); shot('picker'); print('FOCUS',A('dumpsys activity activities | grep -m2 -i resumedactivity'))
A('input swipe 5 1200 800 1200 300'); time.sleep(2); d=dump()
if not any('Gallery' in k for k in d): A('input tap 72 190'); time.sleep(2)
shot('drawer'); d=texts()
k=[k for k in d if k.startswith('T:') and ('Gallery' in k)]
print('GALLERY IN MENU',k)
if k:
    A('input tap 250 1181'); time.sleep(6); shot('gallery'); print('FOCUS',A('dumpsys activity activities | grep -m2 -i resumedactivity')); d=texts()
    k=[k for k in d if k in('T:OK',)]
    if k: tap(d,k[0]); time.sleep(3); d=texts(); shot('gallery2')
    c=[k for k in d if 'Camera' in k]
    if c: tap(d,c[0]); time.sleep(4); shot('folder'); d=texts()
    print([ (k,v[1]) for k,v in d.items() if not k.startswith('T:')][:40])
    th=[]
    A('uiautomator dump /sdcard/u.xml >/dev/null 2>&1')
    for n in re.findall(r'<node [^>]*>',A('cat /sdcard/u.xml')):
        if 'medium_thumbnail' in n or 'media_item_holder' in n:
            q=list(map(int,re.findall(r'\d+',re.search(r'bounds="([^"]*)"',n)[1]))); q not in th and th.append(q)
    print('THUMBS',th); th=[q for q in th if q[2]-q[0]>100]
    uniq={(q[0]//50,q[1]//50):q for q in th}; th=list(uniq.values())
    if th:
        c=lambda q:((q[0]+q[2])//2,(q[1]+q[3])//2); x,y=c(th[0]); A(f'input swipe {x} {y} {x} {y} 900'); time.sleep(1.5)
        if len(th)>1: x,y=c(th[-1]); A(f'input tap {x} {y}'); time.sleep(1.5)
        shot('selected'); d=texts(); print([k for k in d if not k.startswith('T:')][:60])
        k=[k for k in d if 'confirm' in k.lower() or 'fab' in k.lower() or k=='cab_confirm_selection']
        print('CONFIRM',k)
        if k: tap(d,k[0]); time.sleep(6); shot('result'); print('FOCUS',A('dumpsys activity activities | grep -m2 -i resumedactivity')); texts()
print('CRASHES:',A('logcat -d -b crash')[-1500:])
