package local.papermap;
import java.awt.*;
import java.io.File;
import javax.swing.*;
import org.osgi.framework.BundleActivator;
import org.osgi.framework.BundleContext;
import org.freeplane.features.mode.Controller;
import org.freeplane.features.map.NodeModel;

public final class Activator implements BundleActivator {
    private Timer timer;
    private PaperPanel panel;
    private JFrame frame;
    private JSplitPane split;
    private Component normal;
    private File file;
    private String node;
    private boolean logged=false;
    @Override public void start(BundleContext ctx) {
        SwingUtilities.invokeLater(()->{
            timer=new Timer(180,e->tick());timer.start();
        });
    }
    private void tick(){
        try {
            Controller c=Controller.getCurrentController();
            if(c==null || c.getViewController()==null || c.getSelection()==null)return;
            NodeModel sel=c.getSelection().getSelected();
            if(sel==null)return;
            if(panel==null){
                Component main=c.getViewController().getMainFrameComponent();
                Window current=main instanceof Window?(Window)main:SwingUtilities.getWindowAncestor(main);
                if(!(current instanceof JFrame j) || !j.isShowing())return;
                frame=j;
                panel=new PaperPanel();
                normal=frame.getContentPane();
                split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,true,normal,panel);
                split.setResizeWeight(.64);split.setDividerSize(8);split.setOneTouchExpandable(true);
                split.setBorder(null);
                frame.setContentPane(split);
                frame.validate();
                split.setDividerLocation(.64);
                System.out.println("PaperMap viewer ready");
            }
            File active=sel.getMap().getFile();
            String id=sel.getID();
            if(!java.util.Objects.equals(file,active) || !java.util.Objects.equals(id,node)){
                file=active;node=id;panel.select(file,node,sel.getText());
            }
        }catch(Exception | LinkageError ex){
            if(!logged){ex.printStackTrace();logged=true;}
        }
    }
    @Override public void stop(BundleContext context){
        if(timer!=null)timer.stop();
        if(panel!=null)panel.close();
    }
}
