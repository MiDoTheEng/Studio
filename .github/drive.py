import subprocess as sp, re, time, glob, traceback
def sh(c): return sp.run(["adb","shell",c],capture_output=True,text=True).stdout
def dump():
    for _ in range(4):
        sh("uiautomator dump /sdcard/u.xml"); u=sh("cat /sdcard/u.xml").replace("&amp;","&")
        m=re.search(r'text="Close app"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',u)
        if not m: return u
        a=list(map(int,m.groups())); sh(f"input tap {(a[0]+a[2])//2} {(a[1]+a[3])//2}"); time.sleep(3)
    return u
def start(c,w=22):
    """opens the app, closes any emulator pop-up, and opens it again so the first picture is clean"""
    sh("settings put global hide_error_dialogs 1"); sh("logcat -c"); sh(f"am start -n {c}"); time.sleep(w); dump(); sh(f"am start -n {c}"); time.sleep(4)
def find(t,n=6):
    for _ in range(n):
        for x in re.findall(r"<node[^>]*>",dump()):
            m=re.search(r' text="([^"]*)"',x).group(1); d=re.search(r'content-desc="([^"]*)"',x).group(1)
            if t in m or t==d:
                a=list(map(int,re.search(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"',x).groups())); return (a[0]+a[2])//2,(a[1]+a[3])//2
        time.sleep(1)
    print("NOT FOUND",t); LOST.append(t); return None
LOST=[]
def tap(t,wait=2,n=6):
    p=find(t,n)
    if p: sh(f"input tap {p[0]} {p[1]}")
    time.sleep(wait); return p
def shot(n): open(f"out/{n}.png","wb").write(sp.run(["adb","exec-out","screencap","-p"],capture_output=True).stdout)
def back(w=2): sh("input keyevent 4"); time.sleep(w)
def swipe(): sh("input swipe 540 1800 540 600 400"); time.sleep(1.5)
def end(P):
    open("out/log.txt","w").write("LOST %s\n"%LOST+sh("logcat -d -b crash")+"\npid "+sh(f"pidof {P}"))
P="app.studio.videos"
try:
    print(sp.run(["adb","install","-r"]+glob.glob("app/build/outputs/apk/release/*.apk"),capture_output=True,text=True))
    sh("settings put global hide_error_dialogs 1"); sh("logcat -c")
    for q in ("READ_MEDIA_VIDEO","POST_NOTIFICATIONS","RECORD_AUDIO"): sh(f"pm grant {P} android.permission.{q}")
    start(f"{P}/app.studio.HubActivity"); shot("01-hub"); swipe(); shot("02-hub2")
    sh("input swipe 540 600 540 1900 300"); time.sleep(1)
    tap("الألوان"); shot("03-colours"); tap("شفق",4); shot("04-aurora"); tap("الألوان"); tap("دافي",4); tap("مفاتيح API"); shot("04b-keys"); back(2); back(2); sh(f"am start -n {P}/app.studio.HubActivity"); time.sleep(4)
    tap("اقتباسات",5); shot("05-quotes"); swipe(); shot("06-quotes2"); back(3)
    tap("Reel",5); shot("07-reel"); swipe(); shot("08-reel2"); back(3)
    tap("كورة",5); shot("09-kora"); swipe(); shot("10-kora2"); back(3)
    tap("بيت",5); shot("11-bayt"); swipe(); shot("12-bayt2"); back(3)
    swipe(); tap("مواعيد النشر",5); shot("13-slot"); back(3)
    tap("تلقائي",5); shot("14-auto"); tap("أضف فيديو تلقائي",3); shot("15-dialog"); back(2); back(3)
    shot("16-hub-back")
except Exception: traceback.print_exc(); shot("99-stuck")
end(P)
