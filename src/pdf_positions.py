"""Build a lightweight text / figure coordinate index. Source PDFs are read in place."""
from copy import copy
from pathlib import Path
import argparse, hashlib, re, json, unicodedata, io, os
from xml.etree import ElementTree as ET

def sha(data):return hashlib.sha256(data).hexdigest()
def valid(test,reason):
    if not test:raise ValueError(reason)

def quote_stream(glyphs):
    # Expand each glyph only once, retaining its original line and bounding box.
    raw = [(ch, line, glyph) for line, glyph in glyphs
           for ch in unicodedata.normalize('NFKC', glyph['text']).casefold()
           if not ch.isspace() and ch != '\u00ad']
    text = []
    positions = []
    for i, (ch, line, glyph) in enumerate(raw):
        prev = raw[i-1][0] if i else ''
        after = raw[i+1][0] if i+1 < len(raw) else ''
        if ch in '-‐' and prev.isalpha() and after.isalpha() and line != raw[i+1][1]:
            continue  # discretionary line-break hyphen, never a numeric sign
        if ch in '−‐‑–':
            ch = '-'
        if (ch.isalnum() or unicodedata.category(ch).startswith('S') or (ch == '!' and after == '=')
                or ch in '-%‰‱/\\' or (ch in '.,:' and after.isdigit())):
            text.append(ch)
            positions.append((line, glyph))
    return ''.join(text), positions

def norm(text):
    return quote_stream((i, {'text': ch}) for i, line in enumerate(text.splitlines())
                        for ch in line)[0]

def quote_offset(letters, key, qid):
    # Reject substrings that omit a sign or cut through a number, including
    # at the ends of a quote. Count overlapping semantic matches as well.
    found = None
    start = 0
    while key and (start := letters.find(key, start)) >= 0:
        end = start + len(key)
        before = letters[start-1] if start else ''
        after = letters[end:end+1]
        cut_start = key[0].isdigit() and before and (
            before.isdigit() or before in '+-±∓.<>≤≥=≠≈')
        cut_end = key[-1].isdigit() and after and (
            after.isdigit() or after in '.%‰‱' or re.match(r'e[+-]?\d', letters[end:end+3]))
        if not (cut_start or cut_end):
            valid(found is None, 'Ambiguous quote '+qid)
            found = start
        start += 1
    valid(found is not None, 'Unaligned quote '+qid)
    return found

def unrotated(page):
    # pdfminer rotates glyphs before text layout. Extract in reading order
    # instead, without mutating the PDF or its cached pages.
    if not page.rotation:
        return page
    from pdfplumber.page import Page
    obj = copy(page.page_obj)
    obj.attrs = dict(obj.attrs, Rotate=0)
    obj.rotate = 0
    return Page(page.pdf, obj, page.page_number, page.initial_doctop)

class PageFrame:
    """Convert unrotated, top-left MediaBox coordinates to the PDFBox raster."""
    def __init__(self, page, rotation):
        self.rotation = rotation
        valid(rotation in (0, 90, 180, 270), 'Invalid page rotation')
        self.origin = page.mediabox[:2]
        self.width, self.height = page.width, page.height
        x, y, r, b = page.mediabox
        l, t, right, bottom = page.cropbox
        self.visible = max(x,l), max(y,t), min(r,right), min(b,bottom)
        left, top, right, bottom = self.visible
        valid(left < right and top < bottom, 'Empty PDF crop box')

    def source(self, coords, size=None):
        # Explicit boxes use full-page coordinates. Context boxes may have
        # been measured on a scaled copy of the source page.
        x, y = self.origin
        w, h = (self.width, self.height) if size is None else size
        valid(w > 0 and h > 0, 'Invalid page size')
        a, b, c, d = coords
        valid(a < c and b < d, 'Empty source region')
        return (x+a*self.width/w, y+b*self.height/h,
                x+c*self.width/w, y+d*self.height/h)

    def display(self, coords):
        left, top, right, bottom = self.visible
        a, b, c, d = coords
        w, h = right-left, bottom-top
        x, y, r, s = a-left, b-top, c-left, d-top
        if self.rotation == 90:
            return h-s, x, h-y, r
        if self.rotation == 180:
            return w-r, h-s, w-x, h-y
        if self.rotation == 270:
            return y, w-r, s, w-x
        return x, y, r, s

    def rect(self, coords):
        _, _, w, h = self.display(self.visible)
        return rect(self.display(coords), w, h)

    def text_layout(self, page):
        # Some producers pre-rotate the text so it reads horizontally only
        # after /Rotate. Keep glyph coordinates in source space in both cases.
        if self.rotation:
            def aligned(char):
                a, b = char['matrix'][:2]
                return {90: b > abs(a), 180: -a > abs(b), 270: -b > abs(a)}[self.rotation]
            if sum(map(aligned, page.chars)) > len(page.chars)/2:
                line, char = {90: ('ltr','btt'), 180: ('btt','rtl'), 270: ('rtl','ttb')}[self.rotation]
                return dict(line_dir=line, char_dir=char, line_dir_rotated=line,
                            char_dir_rotated=char, line_dir_render='ttb', char_dir_render='ltr')
        return {}

def pdf_link(file, output):
    try:
        return Path(os.path.relpath(file, output.parent.resolve())).as_posix()
    except ValueError:  # different Windows drives
        return str(file)

def box(items,pad=0):
    return [min(v['x0'] for v in items)-pad,min(v['top'] for v in items)-pad,
            max(v['x1'] for v in items)+pad,max(v['bottom'] for v in items)+pad]
def rect(coords,width,height):
    vals=[min(1,max(0,val/(width if i%2==0 else height))) for i,val in enumerate(coords)]
    valid(vals[2]>vals[0] and vals[3]>vals[1],'Empty region')
    return ','.join('%.6f'%x for x in vals)
def region(sid,page,crop,kind,marks=()):
    return '|'.join((sid,str(page),crop,kind,';'.join(marks)))

def index_map(map_file, record_file, side_file, output):
    import pdfplumber
    from PIL import Image
    data=record_file.read_bytes()
    doc=json.loads(data.decode('utf-8-sig'))
    ext=json.loads(side_file.read_text('utf-8-sig'))
    valid(ext['paper']==doc['paper']['key'] and ext['record_sha256']==sha(data),'Review record version first')
    sources={v['id']:v for v in doc['sources']}
    valid(len(sources)==len(doc['sources']), 'Duplicate PDF source ID')
    refs={q['id']:q for q in doc['quotes']}
    refs.update(ext['quotes'])
    refs.update(ext.get('reading_quotes',{}))
    annotations={**ext.get('result_reading',{}),**doc.get('result_reading',{})}
    additional=ext.get('result_targets',{})
    legend_at={};legend_text={}
    for figno,src in ext['figure_captions'].items():
        k='__caption__'+figno
        refs[k]=src
        legend_text[figno]=k
    panels={p['id']:p for p in doc['panels']}
    captions=ext['captions']
    legends=ext['figure_captions']
    files={};regions={};full={};panel_view={};sheets={};hits={};blocks={}
    by=ext['by_node'];special=ext.get('highlight',{})
    contexts=ext.get('pdf_context',{})
    root=ET.parse(map_file).getroot()
    nodes={n.get('ID')[3:]:n for n in root.iter('node') if n.get('ID','').startswith('ID_')}
    parent={v:n for n,obj in nodes.items() for v in [t.get('ID','')[3:] for t in obj.findall('node')]}
    def resolve(k):
        link=nodes[k].get('LINK','')
        return link[4:] if link.startswith('#ID_') and link[4:] in nodes else k
    def panel_key(k):
        if k in panels:return k
        if k.startswith('image-'):return k[6:]
        if k.startswith('view-'):return parent[parent[k]]

    def check_quotes(node, keys):
        missing=[q for q in keys if q not in refs]
        valid(not missing, 'Missing quote for node '+node+': '+', '.join(missing))
    for node,keys in by.items():
        check_quotes(node, keys)
    for pid,keys in additional.items():
        check_quotes(pid, keys)
    for pid,panel in panels.items():
        check_quotes(pid, (panel.get('media') or {}).get('quotes',[]))

    # Register direct anchors before opening PDFs. The first listed table
    # source is authoritative even when a secondary source has more quotes.
    required={}
    def register(owner, sid, pg):
        valid(isinstance(sid,str) and sid and sid in sources, owner+' invalid source '+str(sid))
        valid(type(pg) is int and pg>0, owner+' invalid page '+str(pg))
        required.setdefault(sid,{}).setdefault(pg,owner)
    for qid,q in refs.items():
        register(qid,q.get('source'),q.get('page'))
    for tag,boxes in contexts.items():
        for item in boxes:
            register(tag,item.get('source'),item.get('page'))
            check_quotes(tag,item.get('targets',[]))
    tables={}
    for node in nodes:
        pid=panel_key(resolve(node))
        if pid not in panels or pid in captions or pid in tables:continue
        p=panels[pid]
        num=re.search(r'\bp{1,2}\.\s*(\d+)(?:\s*[–-]\s*(\d+))?\b(?!\s*[–-])',p.get('ref') or '')
        valid(num is not None,pid+' invalid table page reference')
        ids=p.get('sources')
        valid(isinstance(ids,list) and ids, pid+' missing table source')
        first=int(num[1]);last=int(num[2] or num[1])
        valid(first<=last,pid+' invalid table page range')
        register(pid,ids[0],first)
        register(pid,ids[0],last)
        tables[pid]=(ids[0],first,last)
    for sid,areas in ext.get('pdf_body',{}).items():
        for pg in areas:
            register('pdf_body',sid,int(pg))
    for sid,joins in ext.get('paragraph_joins',{}).items():
        for pg in joins:
            register('paragraph_joins',sid,pg)
            register('paragraph_joins',sid,pg+1)
            body=ext.get('pdf_body',{}).get(sid,{})
            valid(body.get(str(pg)) and body.get(str(pg+1)),sid+' missing paragraph body')
    frames={}
    for sid,pages in required.items():
        s=sources[sid]
        file=next((path.resolve() for key in ('path','copy') if s.get(key)
                   for path in (Path(s[key]),record_file.parent/s[key]) if path.is_file()),None)
        valid(file is not None and file.suffix.lower()=='.pdf','Missing source '+sid)
        data=file.read_bytes()
        valid(sha(data)==s['sha256'].lower(),sid+' SHA256 mismatch')
        with pdfplumber.open(io.BytesIO(data)) as pdf:
            files[sid]=(file,len(pdf.pages),s['sha256'])
            for pg,owner in pages.items():
                valid(pg<=len(pdf.pages),owner+' invalid page '+sid+' '+str(pg))
            for pno,page in enumerate(pdf.pages,1):
                if pno not in pages:continue
                targets={k:q for k,q in refs.items() if q['source']==sid and q['page']==pno}
                figs=[k for k,f in legends.items() if f['source']==sid and f['page']==pno]
                body=ext.get('pdf_body',{}).get(sid,{}).get(str(pno))
                rotation=page.rotation
                page=unrotated(page)
                frame=frames[sid,pno]=PageFrame(page,rotation)
                if not targets and not figs and not body:continue
                visible=page.crop(frame.visible) if frame.visible!=page.mediabox else page
                layout=frame.text_layout(visible)
                lines=visible.extract_text_lines(expand_ligatures=False, **layout)
                if body:
                    body=frame.source(body)
                    lines=[l for l in lines if l['x0']>=body[0] and l['top']>=body[1] and l['x1']<=body[2] and l['bottom']<=body[3]]
                    valid(lines,'Empty body area')
                letters,chars=quote_stream((i,c) for i,line in enumerate(lines) for c in line['chars'])
                # Paragraphs are delimited by baseline gaps. Keep every line including unhighlighted context.
                starts=[0]
                bounds=[(line['x0'],line['top'],line['x1'],line['bottom']) for line in lines]
                if layout:bounds=[frame.display(bb) for bb in bounds]
                for i in range(1,len(lines)):
                    a,b=bounds[i-1],bounds[i]
                    if b[1]-a[3]>max(7,(a[3]-a[1])*.71) or abs(a[0]-b[0])>42:
                        starts.append(i)
                starts.append(len(lines))
                if body:
                    blocks[sid,pno]=[tuple(box(lines[first:last],6)) for first,last in zip(starts,starts[1:]) if first<last]
                for qid,q in targets.items():
                    key=norm(q['text']);offset=quote_offset(letters,key,qid)
                    grouped={}
                    for i,char in chars[offset:offset+len(key)]:grouped.setdefault(i,[]).append(char)
                    a=max(idx for idx in starts if idx<=min(grouped))
                    b=min(idx for idx in starts if idx>max(grouped))
                    if qid.startswith('__caption__'):
                        # Use the bounding box of the complete published legend, without the running footer.
                        a=min(grouped);b=max(grouped)+1
                    left,top,right,bottom=box(lines[a:b],6)
                    coords=[frame.rect(box(z,.7)) for z in grouped.values()]
                    hits[qid]=(sid,pno,(left,top,right,bottom),coords)
                    regions[qid]=region(sid,pno,frame.rect([left,top,right,bottom]),'H',coords)
                for fig in figs:
                    # Use the PDF's own image placement. Ambiguous multi-image plates require an explicit box.
                    field=legends[fig]
                    if 'pdf_box' in field:xy=frame.source(field['pdf_box'])
                    else:
                        valid(len(page.images)==1 and len(figs)==1,fig+' needs a checked pdf_box')
                        xy=box(page.images)
                    x,y,x1,y1=xy;w=x1-x;h=y1-y
                    crop=frame.rect([x-6,y-6,x1+6,y1+6])
                    full[fig]=region(sid,pno,crop,'F')
                    legend_at[fig]=regions[legend_text[fig]].split('|')[2]
                    for pid,panel in panels.items():
                        if pid not in captions or panel['figure']!=fig:continue
                        m=panel.get('media',{})
                        target=m.get('rect')
                        if not target:panel_view[pid]=full[fig];continue
                        pic=(record_file.parent/(m.get('full') or panel['preview'])).resolve()
                        valid(pic.is_relative_to(record_file.resolve().parent),'Image outside the article')
                        with Image.open(pic) as image:iw,ih=image.size
                        valid(abs((iw/ih)/(w/h)-1)<.025,fig+' full image ratio changed')
                        a,b,c,f=target
                        valid(0<=a<c<=iw and 0<=b<f<=ih, pid+' crop out of bounds')
                        mark=frame.rect([x+w*a/iw,y+h*b/ih,x+w*c/iw,y+h*f/ih])
                        panel_view[pid]=region(sid,pno,crop,'B',[mark])
    valid(len(refs)==len(regions) and set(panel_view)==set(captions),'Missing page or figure anchors')
    # Join selected sentences sharing a paragraph to avoid scrolling through duplicate text.
    def passage(keys):
        grouped={}
        for k in keys:
            sid,idx,bb,marks=hits[k]
            grouped.setdefault((sid,idx,bb),[]).extend(marks)
        # Continue a paragraph across a physical page break, excluding manuscript running heads.
        at=dict(grouped)
        for sid,idx,bb in list(grouped):
            pages=ext.get('paragraph_joins',{}).get(sid,[])
            if idx-1 in pages and bb==blocks[sid,idx][0]:
                at.setdefault((sid,idx-1,blocks[sid,idx-1][-1]),[])
            if idx in pages and bb==blocks[sid,idx][-1]:
                at.setdefault((sid,idx+1,blocks[sid,idx+1][0]),[])
        out=[]
        for (sid,idx,bb),marks in sorted(at.items()):
            crop=frames[sid,idx].rect(bb)
            out.append(region(sid,idx,crop,'H',list(dict.fromkeys(marks))))
        return out
    # Explicit source-coordinate overrides handle abstract continuations separated by publication footers.
    for tag,boxes in contexts.items():
        val=[]
        for x in boxes:
            sid=x['source'];pg=x['page']
            frame=frames[sid,pg]
            marks=[]
            for qid in x.get('targets',[]):
                valid(hits[qid][:2]==(sid,pg),'Wrong highlight page '+qid)
                marks.extend(hits[qid][3])
            val.append(region(sid,pg,frame.rect(frame.source(x['box'],x['size'])),'H',marks))
        sheets[tag]=val
    title={i:obj.get('TEXT','').replace('\n',' ') for i,obj in nodes.items()}
    label={i:obj.get('TEXT','').split('　')[0].replace('\n','') for i,obj in nodes.items()}
    def source_regions(fig,pid=None):
        meta=legends[fig];src=meta['source'];pg=meta['page']
        keys=[pid] if pid else [k for k in panel_view if panels[k]['figure']==fig]
        text=[];caps=[]
        for k in keys:
            for qid in panels[k].get('media',{}).get('quotes',[])+additional.get(k,[]):
                valid(qid in hits,'Missing quote '+qid)
                if '图注' in refs[qid]['kind']:
                    if pid and hits[qid][:2]==(src,pg):caps.append(qid)
                else:text.append(qid)
        shared=any('共用' in refs[k]['kind'] for k in caps)
        lines=list(dict.fromkeys(v for qid in caps for v in hits[qid][3]))
        result=[region(src,pg,legend_at[fig],'C2' if shared else 'C',lines)]
        # A single paragraph may support several panels. Render it once and mark only the applicable lines.
        for part in passage(list(dict.fromkeys(text))):
            zone=part.split('|');zone[3]='R' if zone[4] else 'R2'
            result.append('|'.join(zone))
        return result
    def reading(pid,p):
        entry=annotations.get(pid)
        if not entry:return p['observation']+'\\n'+p['boundary']
        valid(isinstance(entry,list) and all(isinstance(pair,list) and len(pair)==2 and all(isinstance(t,str) and t.strip() for t in pair) for pair in entry),'Invalid reading '+pid)
        return '\\n\\n'.join(head+'\\n'+para for head,para in entry)
    def one(node):
        k=resolve(node);pid=panel_key(k)
        if pid in captions:
            p=panels[pid];fig=p['figure'];cap=captions[pid]
            qr=p['media']['quotes']+additional.get(pid,[]);text=[z for z in qr if '图注' not in refs[z]['kind']]
            if k.startswith('view-') and '.html#' in nodes[k].get('LINK',''):
                ref=text or qr
                return '原文定位',label[pid]+'　'+cap['title'],cap['zh'],p['boundary'],passage(ref),[refs[z]['text'] for z in ref]
            if k.startswith('view-'):return whole(fig)
            return '整图定位',label[pid]+'　'+cap['title'],cap['zh'],reading(pid,p),[panel_view[pid]]+source_regions(fig,pid),[]
        if pid in tables:
            p=panels[pid];sid,first,last=tables[pid]
            return '附表',title[k],p['mapping'],reading(pid,p),[region(sid,i,'0.050,0.050,0.950,0.950','T') for i in range(first,last+1)],[]
        if k.startswith('group-'):
            figs={panels[z]['figure'] for v in nodes[k].iter('node') if (z:=panel_key(resolve(v.get('ID')[3:]))) in captions}
            if len(figs)==1:return whole(next(iter(figs)))
        main=k
        while main not in by and main not in special and main not in sheets and main in parent:
            main=parent[main]
        qs=by.get(main,[])
        text=[q for q in qs if '图注' not in refs[q]['kind']]
        loc=sheets[main] if main in sheets else passage(text or qs)
        # Do not attach the abstract to an unlinked administrative or software node.
        if main!=k and main in ('n1','n2','n145'):loc=[];text=[]
        if k in special and k not in sheets:
            pp=special[k]
            if k==next(iter(nodes)):return one(pp)
        if k.startswith('lib-') and parent[k] in panels:return one(parent[k])
        old=nodes[k].find("richcontent[@TYPE='NOTE']/html/body")
        comments=[]
        if old is not None:
            lines=[''.join(a.itertext()).strip() for a in old.findall('p')]
            if '汇编说明' in lines:comments=[v for v in lines[lines.index('汇编说明')+1:] if v and v!=title[k]]
        caption='目标句在原文中用黄色标出。' if loc else '此节点没有独立的 PDF 定位。'
        if main!=k and loc:caption='当前显示上级主题的相关原文。'
        if k in sheets:caption=ext.get('context_notes',{}).get(k,caption)
        if k in sheets:
            comments=ext.get('context_summary',{}).get(k,comments)
        return '正文定位',title[k],caption,'\n'.join(comments),loc,[refs[q]['text'] for q in text]
    def whole(fig):
        return '整图',fig+'　'+ext['figure_titles'].get(fig,''),'整张组图及对应图注。','\n'.join(label[k]+'　'+c['title'] for k,c in captions.items() if panels[k]['figure']==fig),[full[fig]]+source_regions(fig),[]
    def plain(t):
        return str(t).replace('\r','').replace('\t',' ').replace('\n','\\n')
    out=['PaperMap\t1\t'+plain(doc['paper']['key'])]
    for sid,(path,n,checksum) in files.items():
        out.append('\t'.join(['D',sid,str(n),checksum,pdf_link(path,output)]))
    for k in nodes:
        mode,t,desc,note,coords,quotes=one(k)
        out.append('\t'.join(map(plain,['N','ID_'+k,mode,t,desc,note,'~'.join(coords),'\n\n'.join(quotes)])))
    output.parent.mkdir(parents=True,exist_ok=True)
    output.write_text('\n'.join(out)+'\n',encoding='utf8')
    print('map',len(nodes),'quotes',len(hits)-len(legends),'figures',len(full),'panels',len(panel_view),'boxes',sum('|B|' in v for v in panel_view.values()))
if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('map',type=Path);parser.add_argument('--record',type=Path);parser.add_argument('--notes',type=Path);parser.add_argument('--out',type=Path)
    a=parser.parse_args();f=a.map.resolve()
    output=a.out or f.parent/'图版'/(f.stem+'.阅读定位.tsv')
    valid(not output.exists(),'Use a fresh staging target')
    index_map(f,a.record or f.parent/'论文记录.json',a.notes or f.parent/'图版/图注与原文.json',output)
