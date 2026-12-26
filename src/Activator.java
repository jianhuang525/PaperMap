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
    private Workspace workspace;
    private Component normal;
    private File file;
    private String node;
    private boolean logged=false;
    @Override public void start(BundleContext ctx) {
        SwingUtilities.invokeLater(()->{
            timer=new Timer(95,e->tick());timer.start();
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
                workspace=new Workspace(j,normal,panel);
                frame.setContentPane(workspace);
                frame.validate();

                System.out.println("PaperMap viewer ready");
            }
            workspace.sync(c,sel);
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
        if(workspace!=null)workspace.close();
        if(panel!=null)panel.close();
    }
}
