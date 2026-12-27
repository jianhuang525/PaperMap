package local.papermap;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import javax.swing.*;
import org.apache.pdfbox.pdmodel.*;
import org.freeplane.features.map.*;
import static local.papermap.ReaderSmoke.*;

/** Headless Freeplane model changes, with no application frame or user preferences. */
public final class ReaderLifecycle {
    private static final Activator plugin=new Activator();
    private static Field field(Object obj,String name){
        try{
            Field f=obj.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f;
        }catch(ReflectiveOperationException ex){throw new AssertionError(ex);}
    }
    private static Object read(Object obj,String name){
        try{return field(obj,name).get(obj);}
        catch(IllegalAccessException ex){throw new AssertionError(ex);}
    }
    private static NodeModel node(Path path){
        MapModel model=new MapModel(null,null,null){
            @Override public File getFile(){return path.toFile();}
        };
        NodeModel root=new NodeModel("sample",model);
        model.setRoot(root);root.setID("ID_a");
        return root;
    }
    private static void index(Path path,String digest,int page)throws Exception{
        Files.write(path,List.of("PaperMap\t1\ttest","D\tS1\t2\t"+digest+"\t../sample.pdf",
                "N\tID_a\t正文定位\tTest\tExample\t\tS1|"+page+"|0,0,1,1|H|\t"));
    }
    private static void empty(){
        if(!sheets().isEmpty()||lookup(panel,"—")==null||lookup(panel,"原页").isEnabled()
                ||read(panel,"book")!=null||read(panel,"current")!=null)
            throw new AssertionError("Stale reader");
    }
    private static void finishWork(ExecutorService worker){
        try{worker.submit(()->{}).get(10,TimeUnit.SECONDS);}
        catch(Exception ex){throw new AssertionError(ex);}
    }
    private static void drain(ExecutorService worker)throws Exception{
        finishWork(worker);
        SwingUtilities.invokeAndWait(()->{});
    }
    private static boolean hasError(java.awt.Container parent){
        for(var child:parent.getComponents()){
            if(child instanceof JTextArea text&&text.getText().contains("版本不一致"))return true;
            if(child instanceof java.awt.Container nested&&hasError(nested))return true;
        }
        return false;
    }
    public static void main(String[] args)throws Exception{
        Path base=Files.createTempDirectory("reader-lifecycle-"),dir=Files.createDirectory(base.resolve("图版"));
        Path table=dir.resolve("sample.阅读定位.tsv"),doc=base.resolve("sample.pdf"),map=base.resolve("sample.mm");
        for(Path path:List.of(base,dir,doc,table))path.toFile().deleteOnExit();
        try(PDDocument pdf=new PDDocument()){
            pdf.addPage(new PDPage());pdf.addPage(new PDPage());pdf.save(doc.toFile());
        }
        String digest=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(doc)));
        index(table,digest,1);
        try{
            SwingUtilities.invokeAndWait(()->{plugin.start(null);plugin.stop(null);});
            SwingUtilities.invokeAndWait(()->{
                if(read(plugin,"timer")!=null)throw new AssertionError("Delayed start after stop");
                plugin.start(null);
            });
            SwingUtilities.invokeAndWait(()->{
                Timer timer=(Timer)read(plugin,"timer");
                if(timer==null||!timer.isRunning())throw new AssertionError("Restart failed");
                plugin.stop(null);
                if(timer.isRunning())throw new AssertionError("Timer leaked");
                panel=new PaperPanel();
                try{field(plugin,"panel").set(plugin,panel);}
                catch(IllegalAccessException ex){throw new AssertionError(ex);}
            });
            var worker=(ExecutorService)read(panel,"worker");
            var maps=(IMapLifeCycleListener)read(plugin,"maps");
            NodeModel first=node(map),second=node(map);
            SwingUtilities.invokeAndWait(()->plugin.sync(null,first));
            awaitSheets(1);waitFor("1 / 2");
            PDDocument original=(PDDocument)((Map<?,?>)read(panel,"docs")).get("S1");
            index(table,digest,2);
            SwingUtilities.invokeAndWait(()->plugin.sync(null,second));
            awaitSheets(1);waitFor("2 / 2");
            if(!original.getDocument().isClosed())throw new AssertionError("Reused old PDF");
            SwingUtilities.invokeAndWait(()->{
                maps.onRemove(first.getMap());
                if(sheets().size()!=1)throw new AssertionError("Inactive close cleared current map");
            });
            index(table,"0".repeat(64),2);
            SwingUtilities.invokeAndWait(()->plugin.sync(null,node(map)));
            drain(worker);drain(worker); // Index callback schedules the render on the same worker.
            SwingUtilities.invokeAndWait(()->{
                if(!hasError(panel)||!sheets().isEmpty()||!((Map<?,?>)read(panel,"docs")).isEmpty()
                        ||!((Map<?,?>)read(panel,"cache")).isEmpty())throw new AssertionError("Stale PDF cache");
                plugin.sync(null,null);empty();
            });
            index(table,digest,1);
            SwingUtilities.invokeAndWait(()->plugin.sync(null,second));
            awaitSheets(1);waitFor("1 / 2");
            PDDocument reopened=(PDDocument)((Map<?,?>)read(panel,"docs")).get("S1");
            SwingUtilities.invokeAndWait(()->{
                ((JButton)lookup(panel,"原页")).doClick(0);
                finishWork(worker); // Hold the EDT until the old image is queued for display.
                plugin.sync(null,null);empty();
            });
            drain(worker);SwingUtilities.invokeAndWait(ReaderLifecycle::empty);
            if(!reopened.getDocument().isClosed())throw new AssertionError("Missing selection kept the PDF open");
            SwingUtilities.invokeAndWait(()->plugin.sync(null,second));
            awaitSheets(1);
            maps.onRemove(second.getMap());
            SwingUtilities.invokeAndWait(()->{empty();plugin.sync(null,second);empty();});
            drain(worker);
            if(!((Map<?,?>)read(panel,"docs")).isEmpty())throw new AssertionError("PDF left open");
            SwingUtilities.invokeAndWait(()->{
                NodeModel pending=node(map);
                plugin.sync(null,pending);
                finishWork(worker); // The library callback is queued but cannot bind before close.
                maps.onRemove(pending.getMap());
                empty();
            });
            drain(worker);SwingUtilities.invokeAndWait(ReaderLifecycle::empty);
            plugin.stop(null);
            SwingUtilities.invokeAndWait(()->{
                if(read(plugin,"panel")!=null||!worker.isShutdown())throw new AssertionError("Stopped off EDT");
            });
            if(!worker.awaitTermination(10,TimeUnit.SECONDS))throw new AssertionError("Worker leaked");
            System.out.println("PASS: same-path reload, PDF verification, close, stale callbacks and plugin restart");
        }finally{
            SwingUtilities.invokeAndWait(()->plugin.stop(null));
        }
    }
}
