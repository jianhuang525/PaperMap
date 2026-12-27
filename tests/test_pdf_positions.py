"""Offline integration tests for the PaperMap PDF index generator."""
from contextlib import redirect_stdout
from hashlib import sha256
from io import BytesIO, StringIO
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

from PIL import Image
from pypdf import PdfReader, PdfWriter
from pypdf.generic import RectangleObject
import pypdfium2 as pdfium
import reportlab
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.pdfgen.canvas import Canvas

ROOT = Path(__file__).resolve().parents[1]
if __name__ == '__main__':
    sys.path.insert(0, str(ROOT))

from src.pdf_positions import index_map, pdf_link


def quote(text, page=1, source='A', qid='q1'):
    return dict(id=qid, source=source, page=page, text=text, kind='text')


def table(sources, ref='p. 2'):
    return dict(id='table', sources=sources, ref=ref, mapping='Table',
                observation='Observation', boundary='Boundary')


def zones(row):
    return [part.split('|') for part in row[6].split('~')]


class PdfPositions(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        font = Path(reportlab.__file__).parent / 'fonts' / 'Vera.ttf'
        pdfmetrics.registerFont(TTFont('TestVera', str(font)))
        (ROOT / 'build').mkdir(exist_ok=True)

    def setUp(self):
        temp = tempfile.TemporaryDirectory(prefix='pdf-positions-', dir=ROOT / 'build')
        self.addCleanup(temp.cleanup)
        self.base = Path(temp.name)
        self.map = self.base / 'test.mm'
        self.out = self.base / '图版' / 'test.阅读定位.tsv'
        self.map.write_text(
            '<map><node ID="ID_root"><node ID="ID_table"/><node ID="ID_context"/>'
            '<node ID="ID_panel"/><node ID="ID_other"/></node></map>', encoding='utf8')
        self.sources = []

    def pdf(self, sid, pages, *, crop=None, origin=(0, 0), image=None, upright=False):
        """Build real PDFs with independent MediaBox, CropBox and /Rotate."""
        buf = BytesIO()
        c = Canvas(buf, pagesize=(600, 800))
        dx, dy = origin
        for angle, lines in pages:
            c.translate(dx, dy)
            if upright:
                c.translate(315, 235)
                c.rotate(angle)
            c.setFont('TestVera', 13)
            for x, y, text in lines:
                c.drawString(x, y, text)
            if image:
                c.drawImage(str(image), 160, 320, 200, 100)
            c.showPage()
        c.save()
        writer = PdfWriter()
        for page, (angle, _) in zip(PdfReader(buf).pages, pages):
            page.mediabox = RectangleObject((dx, dy, dx+600, dy+800))
            if crop:
                l, b, r, t = crop
                page.cropbox = RectangleObject((dx+l, dy+b, dx+r, dy+t))
            page.rotate(angle)
            writer.add_page(page)
        path = self.base / (sid+'.pdf')
        writer.write(str(path))
        self.sources.append(dict(id=sid, path=path.name, sha256=sha256(path.read_bytes()).hexdigest()))
        return path

    def build_index(self, quotes=(), by=None, panels=(), **notes):
        record = self.base / 'record.json'
        side = self.base / 'notes.json'
        doc = dict(paper={'key': 'test'}, sources=self.sources, quotes=quotes, panels=panels)
        record.write_bytes(json.dumps(doc).encode())
        extra = dict(paper='test', record_sha256=sha256(record.read_bytes()).hexdigest(),
                     quotes={}, figure_captions={}, captions={}, by_node=by or {})
        extra.update(notes)
        side.write_bytes(json.dumps(extra).encode())
        with redirect_stdout(StringIO()):
            index_map(self.map, record, side, self.out)
        rows = self.out.read_text(encoding='utf8').splitlines()
        self.assertEqual(rows[0], 'PaperMap\t1\ttest')
        fields = [row.split('\t') for row in rows[1:]]
        return {row[1]: row for row in fields}

    def test_symbol_conflicts_do_not_write_a_table(self):
        self.pdf('A', [(0, [(110, 480, 'Score < 0.05'), (110, 430, 'Effect − 2.7'),
                            (110, 370, 'Test != 1e-3')])])
        for text in ('Score > 0.05', 'Score ≤ 0.05', 'Score < 005', 'Score < 0',
                     'Effect + 2.7', 'Effect 2.7', '+2.7', '2.7', 'Effect − 2',
                     'Test = 1e-3', 'Test != 1'):
            with self.subTest(text=text), self.assertRaisesRegex(ValueError, 'q1'):
                self.build_index([quote(text)], {'root': ['q1']})
            self.assertFalse(self.out.exists())

    def test_semantic_match_retains_glyphs_and_line_breaks(self):
        self.pdf('A', [(0, [(110, 600, 'Score > 0.05'), (110, 500, 'Score < 0.05'),
                            (110, 440, 'The ﬁrst inter-'), (110, 420, 'vention − 2.7')])])
        q = [quote('Score<  0.05'), quote('The first\nintervention -2.7', qid='q2')]
        rows = self.build_index(q, {'root': ['q1'], 'other': ['q2']})
        mark = zones(rows['ID_root'])[0][4]
        self.assertAlmostEqual(float(mark.split(',')[1]), 0.36, delta=0.01)
        self.assertEqual(len(zones(rows['ID_other'])[0][4].split(';')), 2)
        self.assertEqual(rows['ID_other'][7], r'The first\nintervention -2.7')

    def test_ambiguous_quote(self):
        self.pdf('A', [(0, [(120, 500, 'Result'), (120, 400, 'Result')])])
        with self.assertRaisesRegex(ValueError, 'Ambiguous quote q1'):
            self.build_index([quote('Result')])

    def test_table_source_order_and_portable_links(self):
        for sid in ('A', 'B'):
            self.pdf(sid, [(0, [(100, 400, sid+' first')]), (0, [(100, 400, sid+' last')])])
        for ids in (['B'], ['B', 'A'], ['A', 'B']):
            with self.subTest(ids=ids):
                rows = self.build_index([quote('A first')], {'root': ['q1']}, [table(ids)])
                self.assertEqual(zones(rows['ID_table'])[0][:2], [ids[0], '2'])
                self.assertEqual(rows[ids[0]][2], '2')
                self.assertEqual(rows[ids[0]][4], '../'+ids[0]+'.pdf')
        moved = self.base / 'moved'
        moved.mkdir()
        self.base.joinpath('A.pdf').rename(moved / 'A.pdf')
        self.out.parent.rename(moved / '图版')
        linked = moved / '图版' / rows['A'][4]
        self.assertEqual(sha256(linked.read_bytes()).hexdigest(), rows['A'][3])

    def test_direct_sources_without_quotes(self):
        self.pdf('B', [(0, []), (0, [])])
        self.pdf('C', [(0, [])])
        rows = self.build_index(panels=[table(['B'], 'pp. 1–2')], pdf_context={
            'context': [dict(source='C', page=1, size=[600, 800], box=[60, 160, 420, 640])]})
        self.assertEqual([z[:2] for z in zones(rows['ID_table'])], [['B', '1'], ['B', '2']])
        self.assertEqual(zones(rows['ID_context'])[0][:2], ['C', '1'])
        self.assertEqual(rows['ID_other'][6], '')
        self.sources[0]['sha256'] = '0'*64
        with self.assertRaisesRegex(ValueError, 'B SHA256'):
            self.build_index(panels=[table(['B'])])

    def test_absolute_copy_and_cross_drive_fallback(self):
        source = self.pdf('A', [(0, [(100, 400, 'Anchor')])])
        self.sources[0].update(path='unavailable.pdf', copy=str(source))
        rows = self.build_index([quote('Anchor')], {'root': ['q1']})
        self.assertEqual(rows['A'][4], '../A.pdf')
        with patch('src.pdf_positions.os.path.relpath', side_effect=ValueError('different drives')):
            self.assertEqual(pdf_link(source, self.out), str(source))

    def test_invalid_direct_references_never_fall_back(self):
        self.pdf('A', [(0, [(100, 500, 'Parent')])])
        for panel in (table([]), table(['B', 'A'], 'p. 1'), table(['A'], 'p. 0'),
                      table(['A']), table(['A'], 'pp. 2-1'), table(['A'], 'p. ?'),
                      table(['A'], 'pp. 1–')):
            with self.subTest(panel=panel), self.assertRaisesRegex(ValueError, 'table'):
                self.build_index([quote('Parent')], {'root': ['q1']}, [panel])
        for sid, pg in (('B', 1), ('A', 0), ('A', 2), ('A', True)):
            with self.subTest(sid=sid, pg=pg), self.assertRaisesRegex(ValueError, 'context'):
                self.build_index(pdf_context={'context': [dict(source=sid, page=pg)]})
        self.assertFalse(self.out.exists())

    def test_missing_node_targets_are_named(self):
        self.pdf('A', [(0, [(100, 400, 'Anchor')])])
        for kwargs in (dict(by={'other': ['q1', 'q3']}),
                       dict(result_targets={'other': ['q3']}),
                       dict(panels=[dict(id='other', media={'quotes': ['q3']})]),
                       dict(pdf_context={'other': [dict(source='A', page=1, targets=['q3'])]})):
            with self.subTest(kwargs=kwargs), self.assertRaisesRegex(ValueError, 'other.*q3'):
                self.build_index([quote('Anchor')], **kwargs)
            self.assertFalse(self.out.exists())

    def test_explicit_highlight_must_match_its_source(self):
        self.pdf('A', [(0, [(100, 400, 'Anchor')])])
        self.pdf('B', [(0, [])])
        item = dict(source='B', page=1, size=[600, 800], box=[0, 0, 600, 800], targets=['q1'])
        with self.assertRaisesRegex(ValueError, 'Wrong highlight page q1'):
            self.build_index([quote('Anchor')], pdf_context={'context': [item]})
        self.assertFalse(self.out.exists())

    def assert_ink_inside(self, path, page, *rectangles):
        # PDFium applies the PDF's CropBox and Rotate independently of pdfminer.
        with pdfium.PdfDocument(str(path)) as doc:
            raster = doc[page-1].render(scale=2).to_pil().convert('L')
        ink = raster.point(lambda v: 255 if v < 160 else 0).getbbox()
        self.assertIsNotNone(ink)
        for rect in rectangles:
            edges = [float(f)*raster.size[i%2] for i, f in enumerate(rect.split(','))]
            self.assertLessEqual(edges[0], ink[0]+2)
            self.assertLessEqual(edges[1], ink[1]+2)
            self.assertGreaterEqual(edges[2], ink[2]-2)
            self.assertGreaterEqual(edges[3], ink[3]-2)

    def test_real_and_explicit_anchors_on_rendered_pages(self):
        pages = [(angle, [(337, 201, 'Target'), (20, 50, 'Target')])
                 for angle in (0, 90, 180, 270)]
        path = self.pdf('A', pages, crop=(96, 85, 503, 720), origin=(27, -33))
        quotes = [quote('Target', n, qid='q'+str(n)) for n in range(1, 5)]
        context = [dict(source='A', page=q['page'], targets=[q['id']],
                        size=[1200, 1600], box=[650, 1150, 810, 1230]) for q in quotes]
        rows = self.build_index(quotes, {'root': [q['id'] for q in quotes]},
                                pdf_context={'context': context})
        for node in ('ID_root', 'ID_context'):
            self.assertEqual(len(zones(rows[node])), 4)
            for sid, pg, crop, kind, marks in zones(rows[node]):
                with self.subTest(node=node, page=pg):
                    self.assert_ink_inside(path, int(pg), crop, marks)

    def test_cross_page_paragraph_uses_each_page_frame(self):
        path = self.pdf('A', [(0, [(315, 215, 'Start')]), (270, [(170, 550, 'End')])])
        rows = self.build_index([quote('Start')], {'root': ['q1']},
                                pdf_body={'A': {'1': [300, 560, 390, 610],
                                                '2': [150, 200, 225, 280]}},
                                paragraph_joins={'A': [1]})
        first, second = zones(rows['ID_root'])
        self.assert_ink_inside(path, 1, first[2], first[4])
        self.assert_ink_inside(path, 2, second[2])
        self.assertEqual(second[4], '')

    def test_text_compensating_for_page_rotation(self):
        pages = [(angle, [(0, 0, 'First line'), (0, -18, 'Second line')])
                 for angle in (90, 180, 270)]
        path = self.pdf('A', pages, crop=(70, 90, 510, 690), upright=True)
        quotes = [quote('First line Second line', n, qid=str(n)) for n in range(1, 4)]
        rows = self.build_index(quotes, {'root': ['1', '2', '3']})
        for _, pg, crop, _, marks in zones(rows['ID_root']):
            self.assertEqual(len(marks.split(';')), 2)
            self.assert_ink_inside(path, int(pg), crop)

    def test_automatic_and_explicit_figure_panel_boxes(self):
        pic = self.base / 'figure.png'
        image = Image.new('RGB', (200, 100), 'white')
        image.paste('black', (10, 10, 60, 40))
        image.save(pic)
        self.pdf('A', [(90, [(140, 240, 'Legend')])], crop=(100, 80, 500, 710),
                 origin=(23, 41), image=pic)
        panel = dict(id='panel', figure='Fig', observation='O', boundary='B',
                     media=dict(full=pic.name, rect=[10, 10, 60, 40], quotes=[]))
        for field in ({}, {'pdf_box': [160, 380, 360, 480]}):
            rows = self.build_index(panels=[panel, table(['A'], 'p. 1')],
                                    captions={'panel': dict(title='T', zh='Z')},
                                    figure_captions={'Fig': dict(source='A', page=1,
                                                                 text='Legend', **field)})
            self.assertEqual(zones(rows['ID_table'])[0][3], 'T')
            view, legend = zones(rows['ID_panel'])
            self.assertEqual((view[3], legend[3]), ('B', 'C'))
            # The black patch spans x=170..220, y=380..410 in PDF coordinates.
            for value, expected in zip(view[4].split(','), (300/630, 70/400, 330/630, 120/400)):
                self.assertAlmostEqual(float(value), expected, places=6)


if __name__ == '__main__':
    unittest.main()
