"""Create a local, file-by-file Windows package manifest, excluding any paper or settings."""
import sys,os,zipfile,shutil,hashlib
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
if 'icon' in sys.argv:icon();sys.exit()
dep=app/'plugins/org.freeplane.plugin.paperreader/lib/pdfbox.jar'
assert digest(dep)=='28948291a7d6addb91a158292f2e9348d2143720e25a9c87c91bbdd4b088475f'
docs=app/'PaperMap';docs.mkdir(exist_ok=True)
sd=docs/'src';sd.mkdir(exist_ok=True)
for name in ['PaperPanel.java','ReadingNotes.java','Workspace.java','Activator.java','PaperMap.cs','MANIFEST.MF','setup.nsi','package.py','pdf_positions.py','build.ps1','COPYING.txt']:
 if (src/name).is_file():shutil.copyfile(src/name,sd/name)
for name in ('使用说明.md','组件来源.txt'):
 if (src/name).is_file():shutil.copyfile(src/name,docs/name)
with zipfile.ZipFile(dep) as z:
 for n in ('LICENSE','NOTICE'):(docs/('PDFBox-'+n+'.txt')).write_bytes(z.read('META-INF/'+n))
with zipfile.ZipFile(app/'core/org.freeplane.core/lib/freeplaneeditor-1.13.5.jar') as z:
 (docs/'Freeplane-COPYING.txt').write_bytes(z.read('license.txt'))
 (sd/'COPYING.txt').write_bytes(z.read('license.txt'))
paths=sorted(x for x in app.rglob('*') if x.is_file() and x.relative_to(app).parts[0] not in ('reader','app'))
assert all(not any(q in f.name.lower() for q in ['.log','.tmp','qa-paper','.lnk','unins000','图注与原文.json','.tsv','.properties.bak','test.jar','probe.class']) for f in paths)
assert (app/'PaperMap.exe') in paths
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
