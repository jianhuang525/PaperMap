"""Create a local, file-by-file Windows package manifest, excluding any paper or settings."""
import sys,zipfile,shutil,hashlib
from pathlib import Path
from PIL import Image,ImageDraw
src=Path(__file__).resolve().parent
root=src.parent; build=root/'build'; app=build/'app'
def icon():
    im=Image.new('RGBA',(512,512))
    p=ImageDraw.Draw(im)
    p.rounded_rectangle((12,12,500,500),radius=116,fill='#123C42')
    p.line([(246,118),(246,397)],fill='#4F8486',width=8)
    p.line([(92,253),(154,253),(154,146),(203,146)],fill='#93E2CB',width=18,joint='curve')
    p.line([(154,253),(154,362),(203,362)],fill='#93E2CB',width=18,joint='curve')
    for cx,cy,r in [(92,253,36),(194,146,25),(194,362,25)]:
        p.ellipse((cx-r,cy-r,cx+r,cy+r),fill='#80E0C3')
    p.rounded_rectangle((278,98,442,412),radius=21,fill='#F5FCF8')
    for y in (152,191,296,335):p.rounded_rectangle((301,y,420,y+11),radius=4,fill='#64858A')
    p.rectangle((295,223,424,272),fill='#FFCF56')
    p.rounded_rectangle((302,243,416,252),radius=4,fill='#193F44')
    im.save(src/'papermap.ico',sizes=[(i,i) for i in (16,24,32,48,64,128,256)])
def digest(f):
    return hashlib.sha256(f.read_bytes()).hexdigest()

module="plugins/org.freeplane.plugin.paperreader"
sources=("PaperPanel.java","ReadingNotes.java","Workspace.java","Activator.java","PaperMap.cs",
         "MANIFEST.MF","setup.nsi","package.py","pdf_positions.py","build.ps1","freeplane-1.13.5.sha256")
guides=("使用说明.md","组件来源.txt")
def check_payload(app, src):
    # Only the reviewed Freeplane distribution and the explicit build products may ship.
    inventory={}
    for line in (src/"freeplane-1.13.5.sha256").read_text(encoding="utf8").splitlines():
        sha,name=line.split("  ",1)
        if name in inventory: raise ValueError(f"Duplicate Freeplane entry: {name}")
        inventory[name]=sha
    inventory[module+"/lib/pdfbox.jar"]="28948291a7d6addb91a158292f2e9348d2143720e25a9c87c91bbdd4b088475f"
    allowed=set(inventory)|{"PaperMap.exe",module+"/lib/paper.jar",module+"/META-INF/MANIFEST.MF"}
    items=list(app.rglob("*"))
    for f in items:
        if f.is_symlink() or getattr(f,"is_junction",lambda:False)():
            raise ValueError(f"Linked package entry: {f.relative_to(app)}")
    actual={f.relative_to(app).as_posix() for f in items if f.is_file()}
    if actual!=allowed:
        raise ValueError(f"Unexpected files: {sorted(actual-allowed)}. Missing files: {sorted(allowed-actual)}")
    for name,sha in inventory.items():
        if digest(app/name)!=sha: raise ValueError(f"Dependency mismatch: {name}")
    if not (app/"PaperMap.exe").stat().st_size: raise ValueError("Empty launcher")
    manifest=(app/module/"META-INF/MANIFEST.MF").read_bytes()
    if manifest.strip().replace(b"\r\n",b"\n")!=(src/"MANIFEST.MF").read_bytes().strip().replace(b"\r\n",b"\n"):
        raise ValueError("Plugin manifest mismatch")
    with zipfile.ZipFile(app/module/"lib/paper.jar") as z:
        names=z.namelist()
        if z.testzip() or len(names)!=len(set(names)): raise ValueError("Invalid reader JAR")
        roots={"local/papermap/"+n for n in ("Activator","PaperPanel","ReadingNotes","Workspace")}
        for cls in roots:
            if cls+".class" not in names: raise ValueError(f"Missing reader class: {cls}")
        for name in names:
            if name.endswith("/") or name=="META-INF/MANIFEST.MF": continue
            if not name.endswith(".class") or name[:-6].split("$",1)[0] not in roots:
                raise ValueError(f"Unexpected reader JAR entry: {name}")
            if not z.read(name).startswith(b"\xca\xfe\xba\xbe"): raise ValueError(f"Invalid class: {name}")
    return allowed

if __name__=="__main__":
    if 'icon' in sys.argv:icon();sys.exit()
    allowed=check_payload(app,src)
    dep=app/module/"lib/pdfbox.jar"
    docs=app/"PaperMap";sd=docs/"src";sd.mkdir(parents=True)
    for name in sources:shutil.copyfile(src/name,sd/name)
    for name in guides:shutil.copyfile(src/name,docs/name)
    with zipfile.ZipFile(dep) as z:
        for n in ("LICENSE","NOTICE"):(docs/("PDFBox-"+n+".txt")).write_bytes(z.read("META-INF/"+n))
    with zipfile.ZipFile(app/"core/org.freeplane.core/lib/freeplaneeditor-1.13.5.jar") as z:
        (docs/"Freeplane-COPYING.txt").write_bytes(z.read("license.txt"))
        (sd/"COPYING.txt").write_bytes(z.read("license.txt"))
    allowed.update("PaperMap/src/"+name for name in (*sources,"COPYING.txt"))
    allowed.update("PaperMap/"+name for name in (*guides,"PDFBox-LICENSE.txt","PDFBox-NOTICE.txt","Freeplane-COPYING.txt"))
    paths=sorted(app/name for name in allowed)
    manifest=[]; dirs=set(); lines=[]; remove=[];last=None
    for f in paths:
        rel=f.relative_to(app); directory=rel.parent;manifest.append(digest(f)+'  '+rel.as_posix())
        win=str(rel).replace('/','\\').replace('$','$$')
        if directory!=last:
            sub='' if directory==Path('.') else '\\'+str(directory).replace('/','\\').replace('$','$$')
            lines.append('SetOutPath "$INSTDIR'+sub+'"')
            last=directory
        lines.append('File "app/'+rel.as_posix().replace('$','$$')+'"')
        remove.append('Delete "$INSTDIR\\'+win+'"')
        for path in rel.parents:
            if path!=Path('.'):dirs.add(str(path).replace('/','\\').replace('$','$$'))
    remove+=['RMDir "$INSTDIR\\'+n+'"' for n in sorted(dirs,key=lambda n:(-n.count('\\'),n))]
    for name,content in [('payload.nsh',lines),('remove.nsh',remove),('manifest.sha256',manifest)]:
        (build/name).write_text('\n'.join(content)+'\n',encoding='utf8')
    print('files',len(paths),'bytes',sum(p.stat().st_size for p in paths))
