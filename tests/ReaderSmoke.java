package local.papermap;
import java.awt.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import javax.swing.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;

/** Offline component test. Creates its own two-page document; no external fixtures. */
public final class ReaderSmoke {
    static PaperPanel panel;
    static Component lookup(Container parent,String label){
        for(Component c:parent.getComponents()){
            if(c instanceof AbstractButton b&&label.equals(b.getText()))return b;
            if(c instanceof Container n){Component got=lookup(n,label);if(got!=null)return got;}
        }
        return null;
    }
    static void waitFor(String label) throws Exception{
        for(int n=0;n<100;n++){
            boolean[] found={false};
            SwingUtilities.invokeAndWait(()->{
                Component x=lookup(panel,label);
                found[0]=x!=null&&x.isEnabled()&&x.getParent().isVisible();
            });
            if(found[0])return;
            Thread.sleep(80);
        }
        throw new AssertionError(label);
    }
    static void click(String label)throws Exception{
        SwingUtilities.invokeAndWait(()->((JButton)lookup(panel,label)).doClick());
    }
    private static JScrollPane reader(){
        return (JScrollPane)((BorderLayout)panel.getLayout()).getLayoutComponent(BorderLayout.CENTER);
    }
    static List<PaperPanel.Surface> sheets(){
        Container paper=(Container)reader().getViewport().getView();
        return java.util.Arrays.stream(paper.getComponents()).filter(PaperPanel.Surface.class::isInstance)
                .map(PaperPanel.Surface.class::cast).toList();
    }
    static void awaitSheets(int count)throws Exception{
        for(int n=0;n<100;n++){
            boolean[] found={false};
            SwingUtilities.invokeAndWait(()->found[0]=sheets().size()==count);
            if(found[0]){
                SwingUtilities.invokeAndWait(()->layout(reader()));
                return;
            }
            Thread.sleep(80);
        }
        throw new AssertionError("Expected "+count+" rendered sheets");
    }
    private static void scrollTo(int index,int page)throws Exception{
        SwingUtilities.invokeAndWait(()->{
            layout(reader());
            var port=reader().getViewport();
            var sheet=sheets().get(index);
            int bottom=port.getViewSize().height-port.getHeight();
            port.setViewPosition(new Point(0,Math.min(bottom,sheet.getY()+20)));
            if(!port.getViewRect().intersects(sheet.getBounds())||lookup(panel,page+" / 2")==null
                    ||lookup(panel,"‹").isEnabled()!=(page>1)||lookup(panel,"›").isEnabled()!=(page<2))
                throw new AssertionError("Wrong page at sheet "+index);
        });
    }
    private static void checkOriginal(String source,int page)throws Exception{
        click("原页");awaitSheets(1);
        SwingUtilities.invokeAndWait(()->{
            var zone=sheets().get(0).s.z();
            if(!source.equals(zone.sid())||zone.page()!=page||!java.util.Arrays.equals(zone.clip(),PaperPanel.ALL))
                throw new AssertionError("Wrong original: "+zone);
        });
    }
    private static final String[] heads={"研究目的","关键现象","生物学解释","跨图联读","他人解读","独立判断","科研借鉴"};
    private static final String[] bodies={
        "停用补充剂后，菌群差异能维持多久？",
        "两组差距在干预末期最大，停用后缩小。",
        "作者推测菌群响应可能依赖持续的底物供给。",
        "图 2b 中同一批人的代谢物水平也回落。",
        "评论者提出采样间隔可能掩盖短期波动（S3）。",
        "两项指标同步回落，仍无法判断谁先改变。",
        "在停用前后对同一人加密配对采样，比较恢复顺序。"
    };
    private static String noteText(String separator,String between){
        StringBuilder b=new StringBuilder();
        for(int i=0;i<heads.length;i++){
            if(i>0)b.append(between);
            b.append(heads[i]).append(separator).append(bodies[i]);
        }
        return b.toString();
    }
    private static void layout(Container p){
        p.doLayout();
        for(Component c:p.getComponents())if(c instanceof Container q)layout(q);
    }
    private static void checkNotes(int w,String note){
        JPanel p=ReadingNotes.create(note,w);
        if(p==null)throw new AssertionError("No groups");
        p.setSize(p.getPreferredSize());layout(p);
        int i=0,groups=0;
        for(Component c:p.getComponents())if(c instanceof JPanel group){
            if(group.getComponentCount()!=new int[]{2,3,2}[groups++])throw new AssertionError("Reading groups");
            for(Component child:group.getComponents()){
                JPanel row=(JPanel)child;
                JTextArea key=(JTextArea)row.getComponent(0), text=(JTextArea)row.getComponent(1);
                if(!heads[i].equals(key.getText())||!bodies[i++].equals(text.getText())
                        ||!key.getFont().isBold()||text.getFont().isBold()||text.isEditable()
                        ||key.getBounds().intersects(text.getBounds()))throw new AssertionError("Wrong note style");
                for(JTextArea a:List.of(key,text)){
                    if(a.getWidth()<=0||a.getHeight()<=0||a.getX()+a.getWidth()>row.getWidth())
                        throw new AssertionError("Overflow: "+w+" "+a.getBounds());
                    try {
                        var end=a.modelToView2D(a.getDocument().getLength());
                        if(end==null||end.getMaxY()>a.getHeight()+1)throw new AssertionError("Clipped at "+w+": "+a.getText());
                    }catch(javax.swing.text.BadLocationException err){throw new AssertionError(err);}
                }
            }
        }
        if(i!=7||groups!=3)throw new AssertionError("Missing label or group");
    }
    private static void checkReadings(){
        for(int w:List.of(230,340,500,770)){
            checkNotes(w,noteText("　","\n"));
            checkNotes(w,noteText("\n","\n\n"));
            checkNotes(w,noteText("：","\n"));
        }
        if(ReadingNotes.create("研究目的是比较个体。\n普通段落",360)!=null)throw new AssertionError("Prose mistaken for labels");
        if(ReadingNotes.create("目的与现象　两个条件\n解释与联读　观察差异\n判断与借鉴　尚待验证",360)==null)
            throw new AssertionError("Legacy reading");
        JPanel mixed=ReadingNotes.create("Fig. 1a\n【研究目的】原样显示 <b>标记</b>\n**科研借鉴**　为两组保留对照。",360);
        if(mixed==null||mixed.getComponentCount()!=5)throw new AssertionError("Caption or labels missing");
        System.out.println("PASS: seven labels, three groups, plain text, legacy formats and narrow layout");
    }
    public static void main(String[] args)throws Exception{
        SwingUtilities.invokeAndWait(ReaderSmoke::checkReadings);
        Path base=Files.createTempDirectory("papermap-qa-");
        Path doc=base.resolve("示例 01.pdf"),dir=Files.createDirectory(base.resolve("图版"));
        Path refs=dir.resolve("sample.阅读定位.tsv"),map=base.resolve("sample.mm");
        try{
            try(PDDocument pdf=new PDDocument()){
                pdf.addPage(new PDPage(PDRectangle.A4));pdf.addPage(new PDPage(PDRectangle.A4));pdf.save(doc.toFile());
            }
            String digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(doc)));
            String zone="S1|1|0,0,1,1|F|~S1|1|0,.5,1,.9|C|~S1|2|0,0,1,1|R|.1,.2,.7,.3";
            Files.write(refs,List.of("PaperMap\t1\ttest","D\tS1\t2\t"+digest+"\t../"+doc.getFileName(),
                "D\tS2\t2\t"+digest+"\t"+doc,
                "N\tID_a\t整图定位\tTest\tExample\t"+noteText("　","\\n")+"\t"+zone+"~S2|1|0,0,1,1|R|\t",
                "N\tID_b\t正文定位\tText\tExample\t\tS1|2|0,0,1,1|H|.1,.2,.8,.3\t",
                "N\tID_pages\t正文定位\tPages\tExample\t\tS1|1|0,0,1,1|H|~S1|2|0,0,1,1|H|\t",
                "D\tCard\t2\t"+digest+"\t../"+doc.getFileName(),
                "N\tID_title\t文献信息\tTitle\tInfo\t中文摘要\\n译文内容\tCard|1|0,0,1,1|T|~S1|2|0,0,1,1|H|.1,.2,.8,.3\t"));
            SwingUtilities.invokeAndWait(()->{
                panel=new PaperPanel();panel.setSize(730,500);layout(panel);
                panel.select(map.toFile(),"ID_a","Example");
            });
            waitFor("原图注");waitFor("结果解读");waitFor("对应正文");
            waitFor("55%");click("+");waitFor("67%");
            click("原页");waitFor("1 / 2");click("›");waitFor("2 / 2");waitFor("67%");
            click("定位");waitFor("原图注");waitFor("1 / 2");waitFor("55%");
            click("适宽");waitFor("100%");
            click("+");waitFor("122%");click("122%");waitFor("100%");
            SwingUtilities.invokeAndWait(()->panel.select(map.toFile(),"ID_b","Text"));
            waitFor("2 / 2");waitFor("55%");
            SwingUtilities.invokeAndWait(()->panel.select(map.toFile(),"ID_title","Title"));
            waitFor("2 / 2");
            SwingUtilities.invokeAndWait(()->{
                if(lookup(panel,"高亮").isEnabled())throw new AssertionError("Overview still has highlight");
            });
            awaitSheets(2);scrollTo(0,2);checkOriginal("S1",2);click("定位");
            SwingUtilities.invokeAndWait(()->panel.select(map.toFile(),"ID_b","Text"));
            waitFor("高亮");
            System.out.println("PASS: source, sections, zoom, abstract page and scoped highlights");
            SwingUtilities.invokeAndWait(()->panel.select(map.toFile(),"ID_pages","Pages"));
            awaitSheets(2);scrollTo(1,2);scrollTo(0,1);scrollTo(1,2);checkOriginal("S1",2);
            SwingUtilities.invokeAndWait(()->panel.select(map.toFile(),"ID_a","Example"));
            awaitSheets(4);scrollTo(2,2);scrollTo(3,1);checkOriginal("S2",1);
            System.out.println("PASS: continuous text and repeated sections follow the visible PDF source and page");
        }finally{
            if(panel!=null)SwingUtilities.invokeAndWait(()->panel.close());
            for(Path current:List.of(base,dir,doc,refs))current.toFile().deleteOnExit();
        }
    }
}
