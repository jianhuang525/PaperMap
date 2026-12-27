package local.papermap;
import java.awt.*;
import java.io.File;
import java.lang.ref.WeakReference;
import javax.swing.*;
import org.osgi.framework.BundleActivator;
import org.osgi.framework.BundleContext;
import org.freeplane.features.mode.Controller;
import org.freeplane.features.map.IMapLifeCycleListener;
import org.freeplane.features.map.MapModel;
import org.freeplane.features.map.NodeModel;

public final class Activator implements BundleActivator {
    private Timer timer;
    private PaperPanel panel;
    private JFrame frame;
    private Workspace workspace;
    private Container normal;
    private volatile Object run;
    private Controller observed;
    private MapModel model;
    private WeakReference<MapModel> removed=new WeakReference<>(null);
    private final IMapLifeCycleListener maps=new IMapLifeCycleListener(){
        @Override public void onRemove(MapModel closed){
            Runnable reset=()->{
                if(model==null||model==closed)removed=new WeakReference<>(closed);
                if(model==closed)clearSelection();
            };
            if(SwingUtilities.isEventDispatchThread())reset.run();
            else SwingUtilities.invokeLater(reset);
        }
    };
    private File file;
    private String node;
    private boolean logged=false;
    @Override public void start(BundleContext ctx) {
        Object session=new Object();
        run=session;
        SwingUtilities.invokeLater(()->{
            if(run!=session)return;
            if(timer!=null)timer.stop();
            timer=new Timer(95,e->{if(run==session)tick();});
            timer.start();
        });
    }
    private void clearSelection(){
        model=null;file=null;node=null;
        if(panel!=null)panel.clearSelection();
        if(workspace!=null)workspace.clearSelection();
    }
    private void observe(Controller c){
        if(observed==c)return;
        if(observed!=null)observed.removeMapLifeCycleListener(maps);
        observed=c;
        if(c!=null)c.addMapLifeCycleListener(maps);
    }
    private void tick(){
        try {
            Controller c=Controller.getCurrentController();
            observe(c);
            var selection=c==null||c.getViewController()==null?null:c.getSelection();
            sync(c,selection==null?null:selection.getSelected());
        }catch(Exception | LinkageError ex){
            if(!logged){ex.printStackTrace();logged=true;}
        }
    }
    void sync(Controller c,NodeModel sel){
        MapModel active=sel==null?null:sel.getMap();
        // Freeplane may still expose the just-removed selection for one tick.
        if(active==null){
            if(model!=null)clearSelection();
            return;
        }
        if(active==removed.get())return;
        if(panel==null){
            Component main=c.getViewController().getMainFrameComponent();
            if(main==null)return;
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
        if(model!=null&&model!=active)clearSelection();
        if(workspace!=null)workspace.sync(c,sel);
        File path=active.getFile();
        String id=sel.getID();
        if(model!=active || !java.util.Objects.equals(file,path) || !java.util.Objects.equals(id,node)){
            model=active;file=path;node=id;panel.select(file,node,sel.getText());
        }
        panel.syncAbstractColors(sel);
    }
    @Override public void stop(BundleContext context){
        run=null;
        if(SwingUtilities.isEventDispatchThread())dispose();
        else SwingUtilities.invokeLater(this::dispose);
    }
    private void dispose(){
        if(timer!=null){timer.stop();timer=null;}
        observe(null);
        removed.clear();
        model=null;file=null;node=null;logged=false;
        if(workspace!=null)workspace.close();
        if(panel!=null)panel.close();
        if(frame!=null&&workspace!=null&&frame.getContentPane()==workspace){
            frame.setContentPane(normal);
            frame.revalidate();frame.repaint();
        }
        frame=null;normal=null;workspace=null;panel=null;
    }
}
