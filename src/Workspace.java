package local.papermap;

import org.freeplane.core.resources.ResourceController;
import org.freeplane.features.mode.Controller;
import org.freeplane.features.map.NodeModel;
import org.freeplane.features.map.MapModel;
import org.freeplane.features.map.MapController;
import org.freeplane.features.map.IMapChangeListener;
import org.freeplane.features.map.INodeChangeListener;
import org.freeplane.features.map.NodeMoveEvent;
import org.freeplane.features.map.NodeDeletionEvent;
import org.freeplane.view.swing.map.MapView;
import org.freeplane.view.swing.map.NodeView;

import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.util.*;
import java.util.List;
import java.util.prefs.Preferences;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentListener;
import javax.swing.event.DocumentEvent;

/** The application chrome changes the viewport, never the node styles or evidence. */
final class Workspace extends JPanel {
    static final Color DARK=new Color(0x123C42), INK=new Color(0x223F43), GREEN=new Color(0x08766E),
        PEARL=new Color(0xEDF4F2), MUTED=new Color(0x58736F), HAIR=new Color(0xD5E3E0);
    static final float SCALE=PaperPanel.FONT_SCALE;
    static int u(int px){return Math.round(px*SCALE);}
    static Font font(float pt,boolean bold){return PaperPanel.NORMAL.deriveFont(bold?Font.BOLD:Font.PLAIN,pt*SCALE);}
    static final class Key extends JButton {
        boolean dark,active;
        Key(String text,String tip){
            super(text);setFocusable(false);setFocusPainted(false);setBorderPainted(false);
            setContentAreaFilled(false);setOpaque(false);setRolloverEnabled(true);setFont(font(13,false));
            setMargin(new Insets(0,0,0,0));setBorder(new EmptyBorder(u(5),u(10),u(5),u(10)));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));setToolTipText(tip);
            getAccessibleContext().setAccessibleName(tip);
        }
        void on(boolean value){if(active!=value){active=value;repaint();}}
        public Dimension getPreferredSize(){
            FontMetrics fm=getFontMetrics(getFont());
            return new Dimension(Math.max(u(30),fm.stringWidth(getText())+u(20)),Math.max(u(30),fm.getHeight()+u(8)));
        }
        protected void paintComponent(Graphics g){
            Graphics2D a=(Graphics2D)g.create();
            a.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            a.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            boolean hover=isEnabled()&&(getModel().isRollover()||getModel().isPressed());
            boolean checked=active||getModel().isSelected();
            Color bg=dark?(checked?new Color(0xC1EFDE):hover?new Color(0x345D60):new Color(0x204B50))
                    :checked?GREEN:hover?new Color(0xD8EFE7):PEARL;
            Color fg=dark?(checked?DARK:Color.WHITE):checked?Color.WHITE:INK;
            if(!isEnabled())fg=dark?new Color(0x85A4A3):new Color(0x92AAA7);
            if(getModel().isPressed())bg=bg.darker();
            a.setColor(bg);a.fillRoundRect(0,0,getWidth(),getHeight(),u(10),u(10));
            a.setFont(getFont());FontMetrics fm=a.getFontMetrics();
            int x=(getWidth()-fm.stringWidth(getText()))/2;
            a.setColor(fg);a.drawString(getText(),Math.max(1,x),(getHeight()-fm.getHeight())/2+fm.getAscent());
            a.dispose();
        }
    }
    static Key key(String text,String tip,Runnable call){
        Key b=new Key(text,tip);b.addActionListener(e->call.run());return b;
    }
    private static JPanel strip(Color bg){
        JPanel p=new JPanel();p.setBackground(bg);p.setLayout(new BoxLayout(p,BoxLayout.X_AXIS));return p;
    }
    static JLabel label(String title,Color color,boolean bold){
        var l=new JLabel(title);l.setFont(font(13,bold));l.setForeground(color);return l;
    }
    static void put(JPanel row,Component... items){
        for(Component c:items){row.add(c);row.add(Box.createHorizontalStrut(u(4)));}
    }
    final JFrame host;
    final JSplitPane split;
    final JPanel left=new JPanel(new BorderLayout());
    final PaperPanel pdf;
    final Key minus=key("−","缩小导图",()->zoom(.86f)),plus=key("+","放大导图",()->zoom(1.16f));
    final Key scale=key("100%","恢复 100% 缩放",()->setZoom(1f));
    final Key fit=key("适屏","让已展开的导图适合当前画布",this::fitMap);
    final Key follow=key("居中","将当前节点移到画布中央",this::center);
    final Key branch=key("展开","展开或收起选中的分支  ·  空格",this::toggle);
    final Key edit=key("编辑工具","显示或隐藏 Freeplane 编辑工具栏",this::toggleEdit);
    final Key undoNav=key("‹","上一处阅读位置",()->history(-1)),redoNav=key("›","下一处阅读位置",()->history(1));
    final Key home=key("回主干","回到四个分支和编号结果，其他导图回到根节点",this::home);
    final Key[] views=new Key[3];
    final JPanel tools=strip(Color.WHITE);
    final JLabel location=label("导图",MUTED,true);
    final JTextField search=new JTextField();
    final Key findNext=key("查找","查找节点，按 Enter 跳到下一处",()->find(1));
    final JLabel matches=label("",new Color(0xBCDFD9),false);
    final List<NodeModel> trace=new ArrayList<>();
    private final Preferences prefs=Preferences.userRoot().node("local/papermap/view110");
    private int at=-1,mode=1;
    private NodeModel selected;
    private MapModel model;
    private boolean initialized=false,autoFit=true;
    private double fraction;
    private int lastW=-1,lastH=-1;
    private final javax.swing.Timer adjust;
    private final javax.swing.Timer ratioSave;
    private final javax.swing.Timer queryTimer;
    private final List<NodeModel> hits=new ArrayList<>();
    private MapController observed;
    private boolean indexDirty=true,closed=false;
    private final INodeChangeListener textChange=e->indexDirty=true;
    private final IMapChangeListener treeChange=new IMapChangeListener(){
        public void onNodeInserted(NodeModel parent,NodeModel child,int index){indexDirty=true;}
        public void onNodeDeleted(NodeDeletionEvent event){indexDirty=true;}
        public void onNodeMoved(NodeMoveEvent event){indexDirty=true;}
    };
    private int result=-1;
    private final List<NodeModel> figures=new ArrayList<>();
    private int figure=-1;
    private boolean prepared=false;
    private boolean commanded=false;
    private MapView fitted;
    private int fittedWidth=-1,fittedHeight=-1;
    private boolean changing;
    private int resizing=0;
    private boolean folded;
    private final JPanel mainStrip=strip(DARK);
    private final JLabel brand=label("PaperMap",Color.WHITE,true);
    private final Key load=key("打开","打开已有导图  ·  Ctrl+O",()->action("OpenAction"));
    private final Key save=key("保存","保存当前导图  ·  Ctrl+S",()->action("SaveAction"));
    Workspace(JFrame window,Component desktop,PaperPanel reader){
        super(new BorderLayout());host=window;pdf=reader;left.add(desktop,BorderLayout.CENTER);
        left.setMinimumSize(new Dimension(280,220));left.setPreferredSize(new Dimension(740,670));
        split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,true,left,pdf);
        split.setBorder(null);split.setDividerSize(u(7));split.setContinuousLayout(true);
        fraction=Math.max(.33,Math.min(.82,prefs.getDouble("split",.60)));
        split.setResizeWeight(fraction);
        mainStrip.setBorder(new EmptyBorder(u(8),u(12),u(8),u(9)));
        brand.setFont(font(18,true));
        brand.setIcon(new Icon(){
            public int getIconWidth(){return u(29);}public int getIconHeight(){return u(26);}
            public void paintIcon(Component c,Graphics g,int x,int y){
                Graphics2D a=(Graphics2D)g.create();a.translate(x,y);a.scale(SCALE,SCALE);
                a.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                a.setStroke(new BasicStroke(1.8f));a.setColor(new Color(0x8DE6C5));
                a.drawLine(5,13,12,13);a.drawLine(12,5,12,21);a.drawLine(12,5,20,5);a.drawLine(12,21,20,21);
                a.fillOval(0,9,8,8);a.fillOval(17,2,6,6);a.setColor(new Color(0xFFCE71));a.fillOval(17,18,6,6);a.dispose();
            }});
        put(mainStrip,brand,Box.createHorizontalStrut(u(12)),load,save,undoNav,redoNav);
        for(Key b:List.of(load,save,undoNav,redoNav,findNext))b.dark=true;
        search.setFont(font(13,false));search.setToolTipText("标题、关键词、图号或表号，Enter 下一处，Shift+Enter 上一处，Esc 清空");
        search.putClientProperty("JTextField.placeholderText","查找节点或图号，例如 Fig. 3c");
        search.putClientProperty("JComponent.roundRect",true);
        search.setMinimumSize(new Dimension(u(95),u(29)));search.setPreferredSize(new Dimension(u(260),u(31)));
        search.setMaximumSize(new Dimension(u(355),u(33)));
        queryTimer=new javax.swing.Timer(155,e->index());queryTimer.setRepeats(false);
        search.getDocument().addDocumentListener(new DocumentListener(){
            public void insertUpdate(DocumentEvent e){reset();}
            public void removeUpdate(DocumentEvent e){reset();}
            public void changedUpdate(DocumentEvent e){reset();}
            void reset(){result=-1;queryTimer.restart();}
        });
        search.addActionListener(e->find(1));
        pdf.wireFigures(()->figureMove(-1),()->figureMove(1));
        search.getInputMap().put(KeyStroke.getKeyStroke("shift ENTER"),"previous");
        search.getActionMap().put("previous",new AbstractAction(){public void actionPerformed(ActionEvent e){find(-1);}});
        search.getInputMap().put(KeyStroke.getKeyStroke("ESCAPE"),"clear");
        search.getActionMap().put("clear",new AbstractAction(){public void actionPerformed(ActionEvent e){search.setText("");mapFocus();}});
        mainStrip.add(Box.createHorizontalGlue());put(mainStrip,search,findNext,matches);mainStrip.add(Box.createHorizontalGlue());
        for(int i=0;i<3;i++){
            int k=i;String name=new String[]{"导图","双栏","阅读"}[i];
            Key b=views[i]=key(name,name+"视图  ·  Alt+"+(i+1),()->showMode(k));
            b.dark=true;put(mainStrip,b);
            bind(KeyStroke.getKeyStroke("alt "+(i+1)),"layout-"+k,()->showMode(k));
        }
        bind(KeyStroke.getKeyStroke("alt Q"),"search",()->{search.requestFocusInWindow();search.selectAll();});
        mainStrip.setMinimumSize(new Dimension(u(400),u(42)));
        add(mainStrip,BorderLayout.NORTH);add(split,BorderLayout.CENTER);
        tools.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0,0,1,0,HAIR),new EmptyBorder(u(6),u(10),u(6),u(6))));
        put(tools,home,branch,follow,location);
        tools.add(Box.createHorizontalGlue());
        put(tools,minus,scale,plus,fit,edit);
        left.add(tools,BorderLayout.NORTH);
        adjust=new javax.swing.Timer(160,e->{
            if(closed||model==null)return;
            MapView view=view();
            if(view!=null&&view.isShowing()&&mode!=2){if(autoFit)fitCanvas(view);else keepVisible(view,false);}
        });adjust.setRepeats(false);
        ratioSave=new javax.swing.Timer(300,e->{
            if(mode==1&&split.getWidth()>0&&!changing){
                fraction=Math.min(.82,Math.max(.33,split.getDividerLocation()/(double)split.getWidth()));
                prefs.putDouble("split",fraction);split.setResizeWeight(fraction);
            }
        });ratioSave.setRepeats(false);
        split.addPropertyChangeListener(JSplitPane.DIVIDER_LOCATION_PROPERTY,e->{if(!closed&&initialized&&!changing&&mode==1)ratioSave.restart();});
        left.addComponentListener(new ComponentAdapter(){public void componentResized(ComponentEvent e){if(!closed){sizeControls();adjust.restart();}}});
        addComponentListener(new ComponentAdapter(){public void componentResized(ComponentEvent e){sizeControls();}});
        var props=ResourceController.getResourceController();
        if(!props.getBooleanProperty("papermap.navigation.v110",false)){
            props.setProperty("fold_on_click_inside",false);
            props.setProperty("mouse_over_selection","disabled");
            props.setProperty("mouse_over_folding","disabled");
            props.setProperty("papermap.navigation.v110",true);
        }
        SwingUtilities.invokeLater(()->{if(!closed){showMode(1);sizeControls();initialized=true;}});
    }
    private void sizeControls(){
        int w=getWidth(),l=left.getWidth();
        undoNav.setVisible(w>u(535));redoNav.setVisible(w>u(535));
        search.setVisible(w>u(420));
        search.setMinimumSize(new Dimension(u(94),u(30)));
        brand.setText(w>u(840)?"PaperMap":"");
        load.setVisible(w>u(670));save.setVisible(w>u(725));matches.setVisible(w>u(820));
        findNext.setVisible(w>u(600));location.setVisible(l>u(755));
        follow.setVisible(l>u(514));minus.setVisible(l>u(450));plus.setVisible(l>u(450));scale.setVisible(l>u(553));
        branch.setVisible(l>u(337));edit.setText(l<u(620)?"编辑":"编辑工具");
        tools.revalidate();mainStrip.revalidate();
    }
    private void bind(KeyStroke key,String name,Runnable fn){
        getInputMap(WHEN_IN_FOCUSED_WINDOW).put(key,name);
        getActionMap().put(name,new AbstractAction(){public void actionPerformed(ActionEvent e){fn.run();}});
    }
    private Controller controller(){return Controller.getCurrentController();}
    private MapView view(){
        var a=controller().getMapViewManager().getMapViewComponent();
        if(a instanceof MapView m)return m;
        return a==null?null:MapView.getMapView(a);
    }
    private void mapFocus(){MapView m=view();if(m!=null)m.requestFocusInWindow();}
    private void action(String key){
        var a=controller().getModeController().getAction(key);
        if(a==null){Toolkit.getDefaultToolkit().beep();return;}
        if(a.isEnabled())a.actionPerformed(new ActionEvent(this,ActionEvent.ACTION_PERFORMED,key));
    }
    private void toggleEdit(){
        action("ToggleToolbarAction");
        adjust.restart();
    }
    void showMode(int s){
        int serial=++resizing;
        if(mode==1&&s!=1&&split.getWidth()>0&&split.getDividerLocation()>0){
            fraction=Math.max(.33,Math.min(.82,split.getDividerLocation()/(double)split.getWidth()));
        }
        changing=true;ratioSave.stop();mode=s;
        left.setVisible(s!=2);pdf.setVisible(s!=0);
        split.setDividerSize(s==1?u(7):0);
        for(int i=0;i<views.length;i++)views[i].on(i==s);
        split.setResizeWeight(s==1?fraction:(s==0?1:0));
        split.revalidate();revalidate();
        SwingUtilities.invokeLater(()->{
            if(closed||serial!=resizing)return;
            split.setDividerLocation(mode==1?fraction:(mode==0?1.0:0.0));
            changing=false;sizeControls();adjust.restart();if(mode!=2)mapFocus();
        });
    }
    private void center(){
        if(selected==null)return;
        controller().getSelection().scrollNodeToCenter(selected);
        mapFocus();
    }
    private void toggle(){
        if(selected==null||selected.isRoot()||!selected.hasChildren())return;
        controller().getModeController().getMapController().toggleFoldedAndScroll(selected);
        mapFocus();adjust.restart();
    }
    private void zoom(float factor){setZoom(controller().getMapViewManager().getZoom()*factor);}
    private void setZoom(float value){
        autoFit=false;fit.on(false);fitted=null;
        controller().getMapViewManager().setZoom(Math.min(3.2f,Math.max(.28f,value)));adjust.restart();
    }
    private void fitMap(){autoFit=true;fit.on(true);commanded=true;adjust.restart();}
    private void fitCanvas(MapView m){
        NodeView root=m.getRoot();if(root==null)return;
        Rectangle r=root.getInnerBounds();Rectangle vp=m.getVisibleRect();
        if(vp.width<120||vp.height<120||r.width<10||r.height<10)return;
        float z=m.getZoom();
        float best=z*Math.min((vp.width-u(70))/(float)r.width,(vp.height-u(76))/(float)r.height);
        if(commanded){fitted=m;fittedWidth=Math.round(r.width/z);fittedHeight=Math.round(r.height/z);}
        boolean same=fitted==m&&Math.abs(fittedWidth-r.width/z)<34&&Math.abs(fittedHeight-r.height/z)<34;
        float min=(same||r.width/z<1350&&r.height/z<840)?.30f:.80f;
        float v=Math.min(1.65f,Math.max(min,best));
        commanded=false;
        if(Math.abs(v-z)>.065f)controller().getMapViewManager().setZoom(v);
        javax.swing.Timer later=new javax.swing.Timer(115,e->{if(!closed&&model!=null&&view()==m&&m.isShowing()&&autoFit)keepVisible(m,true);});later.setRepeats(false);later.start();
    }
    private void keepVisible(MapView m,boolean all){
        var root=m.getRoot();if(root==null)return;
        var r=SwingUtilities.convertRectangle(root,root.getInnerBounds(),m);
        var v=m.getVisibleRect();
        if(v.width==0||v.height==0)return;
        if(all && r.width<=v.width+3 && r.height<=v.height+3){
            int x=(int)(r.getCenterX()-v.width*.50),y=(int)(r.getCenterY()-v.height*.50);
            m.scrollRectToVisible(new Rectangle(Math.max(0,x),Math.max(0,y),v.width,v.height));return;
        }
        NodeView nv=m.getSelected();if(nv==null)return;
        Rectangle rect=SwingUtilities.convertRectangle(nv,nv.getInnerBounds(),m);
        if(rect.width<v.width-u(30)&&rect.height<v.height-u(30)){
            rect.grow(u(14),u(14));m.scrollRectToVisible(rect);
        }else controller().getSelection().scrollNodeToVisible(nv.getNode());
        if(all&&selected!=null&&!selected.isRoot()){
            Rectangle hit=SwingUtilities.convertRectangle(nv.getMainView(),new Rectangle(nv.getMainView().getSize()),m);
            Rectangle current=m.getVisibleRect();
            if(!current.contains(hit) || hit.getCenterY()>current.y+current.height*.77 || hit.getCenterY()<current.y+current.height*.19){
                int x=(int)(hit.getCenterX()-current.width*.52),y=(int)(hit.getCenterY()-current.height*.46);
                if(hit.width<current.width*.90)m.scrollRectToVisible(new Rectangle(Math.max(0,x),Math.max(0,y),current.width,current.height));
            }
        }
    }
    private void gotoNode(NodeModel n){
        if(!attached(model,n))return;
        if(mode==2)showMode(1);
        var c=controller();var control=c.getModeController().getMapController();
        for(NodeModel parent:n.getPathToRoot()){
            if(parent==n)continue;
            if(control.isFolded(parent))control.unfold(parent,c.getSelection().getFilter());
        }
        c.getSelection().selectAsTheOnlyOneSelected(n);c.getSelection().scrollNodeToVisible(n);
        adjust.restart();
    }
    static boolean attached(MapModel model,NodeModel n){
        return model!=null && n!=null && n.getMap()==model &&
            (n==model.getRootNode() || n.isDescendantOf(model.getRootNode()));
    }
    static NodeModel paperResults(NodeModel root){
        NodeModel top=root;
        if(root.getChildCount()==1 && "摘要".equals(root.getChildren().get(0).getText().strip()))
            top=root.getChildren().get(0);
        // A literal "结果" alone is common in ordinary maps. Require the paper structure.
        if(top==root){
            Set<String> names=new HashSet<>();
            for(NodeModel n:top.getChildren())names.add(n.getText().strip());
            if(!names.containsAll(List.of("前言","方法","结果","意义")))return null;
        }
        for(NodeModel n:top.getChildren())if("结果".equals(n.getText().strip()))return n;
        return null;
    }
    private void home(){
        if(model==null)return;
        var root=model.getRootNode();if(root==null)return;
        search.setText("");matches.setText("");
        var c=controller();var control=c.getModeController().getMapController();
        NodeModel results=paperResults(root);
        if(results!=null&&results.hasChildren()){
            gotoNode(results);
            if(control.isFolded(results))control.unfold(results,c.getSelection().getFilter());
            for(NodeModel branch:results.getParentNode().getChildren())if(branch!=results&&branch.hasChildren()&&!control.isFolded(branch))control.fold(branch);
            for(NodeModel result:results.getChildren())if(result.hasChildren()&&!control.isFolded(result))control.fold(result);
        }else gotoNode(root);
        fitMap();
    }
    private void history(int delta){
        int i=at+delta;
        while(i>=0&&i<trace.size()){
            var n=trace.get(i);
            if(attached(model,n)){at=i;gotoNode(n);return;}
            i+=delta;
        }
    }
    private static String normalize(String s){return s.toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{Z}._·-]+","");}
    private void index(){
        String q=normalize(search.getText());
        List<NodeModel> found=searchNodes(model,q);
        if(!hits.equals(found)){result=-1;hits.clear();hits.addAll(found);}
        matches.setText(q.isEmpty()||model==null?"":hits.size()+" 项");
    }
    static List<NodeModel> searchNodes(MapModel model,String q){
        var hits=new ArrayList<NodeModel>();
        if(q.isEmpty()||model==null||model.getRootNode()==null)return hits;
        var queued=new ArrayDeque<NodeModel>();queued.add(model.getRootNode());
        var later=new ArrayList<NodeModel>();
        while(!queued.isEmpty()){
            NodeModel n=queued.removeFirst();String t=normalize(n.getText());
            if(t.contains(q)){
                String id=n.getID();
                if((id!=null&&id.matches("ID_P[0-9]+")&&t.startsWith(q))||("ID_R"+q.replace("结果","")).equals(id))hits.add(n);
                else later.add(n);
            }
            queued.addAll(n.getChildren());
        }
        hits.addAll(later);return hits;
    }
    static List<NodeModel> figureNodes(MapModel model){
        var figures=new ArrayList<NodeModel>();
        if(model==null||model.getRootNode()==null)return figures;
        var queue=new ArrayDeque<NodeModel>();queue.add(model.getRootNode());
        while(!queue.isEmpty()){
            NodeModel n=queue.removeFirst();
            String key=n.getID();
            if(key!=null&&key.matches("ID_P[0-9]+")&&n.getText().strip().startsWith("Fig."))figures.add(n);
            queue.addAll(n.getChildren());
        }
        figures.sort(Comparator.comparing(n->new java.math.BigInteger(n.getID().substring(4))));
        return figures;
    }
    private void refreshNavigation(NodeModel sel){
        if(indexDirty){
            indexDirty=false;
            figures.clear();figures.addAll(figureNodes(model));
            if(!search.getText().isEmpty())index();
        }
        figure=-1;
        for(NodeModel a=sel;a!=null&&figure<0;a=a.getParentNode())figure=figures.indexOf(a);
        pdf.figureState(!figures.isEmpty(),figure!=0,figure<figures.size()-1);
    }
    private void figureMove(int delta){
        if(indexDirty)refreshNavigation(selected);
        int dest=figure<0?(delta<0?figures.size()-1:0):figure+delta;
        if(dest>=0&&dest<figures.size()){
            boolean reading=mode==2;
            gotoNode(figures.get(dest));
            if(reading)showMode(2);
        }
    }
    private void find(int delta){
        queryTimer.stop();index();
        if(hits.isEmpty()){matches.setText("无匹配");search.requestFocusInWindow();return;}
        result=result<0?(delta>0?0:hits.size()-1):Math.floorMod(result+delta,hits.size());
        matches.setText((result+1)+"/"+hits.size());gotoNode(hits.get(result));
    }
    void sync(Controller c,NodeModel sel){
        var toolbar=c.getModeController().getAction("ToggleToolbarAction");
        if(toolbar instanceof org.freeplane.features.ui.ToggleToolbarAction nativeTools){
            if(!prepared){
                prepared=true;
                if(nativeTools.isVisible())toggleEdit();
            }
            edit.on(nativeTools.isVisible());
        }
        MapController control=c.getModeController().getMapController();
        if(model!=sel.getMap()||observed!=control){
            clearSelection();
            model=sel.getMap();observed=control;
            observed.addNodeChangeListener(textChange);observed.addMapChangeListener(treeChange);
            autoFit=true;commanded=false;fit.on(true);adjust.restart();
        }
        boolean changed=selected!=sel;
        boolean now=c.getModeController().getMapController().isFolded(sel);
        if(changed||indexDirty)refreshNavigation(sel);
        if(changed){
            selected=sel;
            if(at<0||trace.get(at)!=sel){
                while(trace.size()>at+1)trace.remove(trace.size()-1);
                trace.add(sel);if(trace.size()>100)trace.remove(0);at=trace.size()-1;
            }
        }
        undoNav.setEnabled(at>0);redoNav.setEnabled(at>=0&&at<trace.size()-1);
        if(changed||now!=folded||branch.isEnabled()!=(sel.hasChildren()&&!sel.isRoot())){
            folded=now;branch.setText(!sel.hasChildren()?"展开":now?"展开":"收起");
            branch.setEnabled(sel.hasChildren()&&!sel.isRoot());
            var par=sel.getParentNode();String t=par==null?"根节点":par.getText().replaceAll("\\s+"," ");
            location.setText(t.length()>14?t.substring(0,14)+"…":t);
            location.setToolTipText(t);
            if(!changed||now)adjust.restart();
        }
        MapView m=view();
        if(m!=null){
            String text=Math.round(m.getZoom()*100)+"%";
            if(!text.equals(scale.getText()))scale.setText(text);
            NodeView r=m.getRoot();
            if(r!=null){Rectangle a=r.getInnerBounds();if(lastW!=a.width||lastH!=a.height){lastW=a.width;lastH=a.height;adjust.restart();}}
        }
    }
    void clearSelection(){
        if(observed!=null){
            observed.removeNodeChangeListener(textChange);observed.removeMapChangeListener(treeChange);
            observed=null;
        }
        model=null;selected=null;fitted=null;indexDirty=true;
        at=result=figure=-1;trace.clear();hits.clear();figures.clear();
        search.setText("");queryTimer.stop();matches.setText("");location.setText("导图");
        undoNav.setEnabled(false);redoNav.setEnabled(false);branch.setEnabled(false);
        pdf.figureState(false,false,false);
    }
    void close(){closed=true;clearSelection();adjust.stop();ratioSave.stop();}
}
