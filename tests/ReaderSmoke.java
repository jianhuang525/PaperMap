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
    public static void main(String[] args)throws Exception{
        Path base=Files.createTempDirectory("papermap-qa-");
        Path doc=base.resolve("fixture.pdf"),dir=Files.createDirectory(base.resolve("图版"));
        Path refs=dir.resolve("sample.阅读定位.tsv"),map=base.resolve("sample.mm");
        try{
            try(PDDocument pdf=new PDDocument()){
                pdf.addPage(new PDPage(PDRectangle.A4));pdf.addPage(new PDPage(PDRectangle.A4));pdf.save(doc.toFile());
            }
            String digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(doc)));
            String zone="S1|1|0,0,1,1|F|~S1|1|0,.5,1,.9|C|~S1|2|0,0,1,1|R|.1,.2,.7,.3";
            Files.write(refs,List.of("PaperMap\t1\ttest","D\tS1\t2\t"+digest+"\t"+doc,
                "N\tID_a\t整图定位\tTest\tExample\tObservation\t"+zone+"\t"));
            SwingUtilities.invokeAndWait(()->{
                panel=new PaperPanel();panel.setSize(730,800);panel.doLayout();
                panel.select(map.toFile(),"ID_a","Example");
            });
            waitFor("原图注");waitFor("结果解读");waitFor("对应正文");
            click("原页");waitFor("1 / 2");click("›");waitFor("2 / 2");
            click("定位");waitFor("原图注");waitFor("1 / 2");
            click("+");waitFor("122%");click("122%");waitFor("100%");
            System.out.println("PASS: source, sections, paging, return, zoom and fit");
        }finally{
            if(panel!=null)SwingUtilities.invokeAndWait(()->panel.close());
            for(Path current:List.of(base,dir,doc,refs))current.toFile().deleteOnExit();
        }
    }
}
