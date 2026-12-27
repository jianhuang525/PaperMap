package local.papermap;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import javax.swing.*;
import javax.swing.text.*;
import org.freeplane.features.map.NodeModel;
import org.freeplane.features.mode.Controller;
import org.freeplane.features.nodestyle.NodeStyleController;
import org.freeplane.features.nodestyle.NodeStyleModel;
import org.freeplane.features.styles.LogicalStyleController.StyleOption;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;

final class PaperPanel extends JPanel {
    private static final double DEFAULT_ZOOM=0.55;
    private static String zoomLabel(double value){return Math.round(value*100)+"%";}
    static final Color WHITE=Color.WHITE, INK=new Color(0x1B3239), ACCENT=new Color(0x006960), SOFT=new Color(0xEDF2F1), DIM=new Color(0x587174);
    static final float FONT_SCALE=Math.max(1f,Math.min(1.55f,UIManager.getFont("Label.font").getSize2D()/12f));
    static final Font NORMAL=new Font("Microsoft YaHei",Font.PLAIN,14);
    static final double[] ALL={0,0,1,1};
    record Source(String id,int pages,String sha,Path file){}
    record Zone(String sid,int page,double[] clip,String type,List<double[]> marks){}
    record Entry(String mode,String title,String desc,String notes,List<Zone> zones,String quote){
        boolean abstractView(){
            return mode.equals("文献信息") || mode.equals("摘要") ||
                (mode.equals("正文定位") && (title.strip().equals("摘要") || notes.startsWith("中文摘要\n")));
        }
        boolean hasTranslation(){return abstractView() && notes.startsWith("中文摘要\n");}
        Zone primary(){
            if(abstractView())for(Zone z:zones)if(!z.sid.equals("Card"))return z;
            return zones.get(0);
        }
    }
    record Sheet(Zone z,BufferedImage image){}
    record Library(Map<String,Source> files,Map<String,Entry> entries,Map<String,String[]> abstractKeys){
        Library(Map<String,Source> files,Map<String,Entry> entries){this(files,entries,Map.of());}
    }
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"PaperMap-PDF");t.setDaemon(true);return t;});
    private final Map<String,PDDocument> docs=new HashMap<>();
    private final LinkedHashMap<String,BufferedImage> cache=new LinkedHashMap<>(6,.75f,true){
        protected boolean removeEldestEntry(Map.Entry<String,BufferedImage> e){return size()>4;}
    };
    private final JLabel type=label("论文阅读",12,true,ACCENT);
    private final JTextArea title=new JTextArea("打开导图，点选节点");
    private final JButton counter=button("—","输入页码跳转"),percent=button(zoomLabel(DEFAULT_ZOOM),"恢复适宽");
    private final JPanel paper=box(SOFT);
    private final JPanel sections=new JPanel(new GridLayout(1,4,4,0));
    private final Map<String,Component> sectionAt=new LinkedHashMap<>();
    private final Map<String,Zone> sectionSource=new HashMap<>();
    private final Map<String,JButton> tabs=new LinkedHashMap<>();
    private String here="整图";
    private final JScrollPane scroll=new JScrollPane(paper);
    private final JButton back=button("定位","回到导图选中的段落或组图"),prev=button("‹","上一页"),next=button("›","下一页");
    private final JButton minus=button("−","缩小"),plus=button("+","放大"),full=button("原页","查看完整 PDF 页面");
    private final JButton fit=button("适宽","按栏宽显示"), open=button("打开 PDF","打开本机 PDF 文件");
    private final Workspace.Key overlay=new Workspace.Key("高亮","显示或隐藏高亮和框选");
    private final JPanel readerControls=box(WHITE);
    private final JPanel pages=row(WHITE), zoomer=row(WHITE);
    private final JButton beforeFigure=button("上一图","转到上一张子图"),afterFigure=button("下一图","转到下一张子图");
    private final JPanel pair=row(WHITE);
    private boolean tracking;
    private final Map<String,String> resume=new LinkedHashMap<>();
    private int pendingAnchor=-1;
    private String lastLayout="";
    private final javax.swing.Timer resize;
    private volatile int workId=0;
    private volatile int libraryId=0;
    private File map;
    private String last="",labelText="";
    private Library book;
    private Entry current;
    private List<Zone> visible=List.of();
    private String sid="";
    private int page=1;
    private boolean original=false;
    private double zoom=DEFAULT_ZOOM;
    private boolean manual=false;
    private static JLabel label(String t,int sz,boolean bold,Color color){
        JLabel a=new JLabel(t);a.putClientProperty("html.disable",Boolean.TRUE);
        a.setFont(NORMAL.deriveFont(bold?Font.BOLD:Font.PLAIN,sz*FONT_SCALE));a.setForeground(color);return a;
    }
    private static JPanel box(Color color){
        JPanel p=new JPanel();p.setBackground(color);p.setLayout(new BoxLayout(p,BoxLayout.Y_AXIS));return p;
    }
    private static JPanel row(Color c){
        JPanel p=new JPanel(new FlowLayout(FlowLayout.LEFT,4,3));p.setBackground(c);return p;
    }
    private static JButton button(String text,String tip){
        return new Workspace.Key(text,tip);
    }
    private static void on(JButton b,boolean active){if(b instanceof Workspace.Key key)key.on(active);}
    static String readingText(String title,String notes){
        if(!(notes.startsWith("中文摘要\n")||title.strip().equals("结果"))||!notes.contains("粗框表示摘要直接陈述"))return notes;
        // Earlier exports inserted a stock legend as a standalone paragraph.
        List<String> keep=new ArrayList<>();
        for(String line:notes.split("\n",-1)){
            if((line.startsWith("主题色粗框表示摘要直接陈述，")||line.startsWith("深色粗框表示摘要直接陈述，"))
                &&line.endsWith("等级只针对该条表述，详见节点备注。"))continue;
            keep.add(line);
        }
        return String.join("\n",keep);
    }
    record Run(int start,int end,String branch){}
    // A rows describe reviewed text ranges, never exported colors. An optional
    // legend after the verified prefix belongs to the reader, not the abstract.
    static List<Run> abstractRuns(String text,String[] row){
        if(row==null||row.length!=4||!row[0].equals("A"))return List.of();
        List<Run> runs=new ArrayList<>();
        int start=0;
        try{
            for(String part:row[3].split(",",-1)){
                String[] pair=part.split(":",-1);
                if(pair.length!=2||!Set.of("前言","方法","结果","讨论","意义").contains(pair[0]))return List.of();
                int count=Integer.parseInt(pair[1]);
                if(count<1)return List.of();
                int end=text.offsetByCodePoints(start,count);
                runs.add(new Run(start,end,pair[0]));
                start=end;
            }
            if(start<text.length()&&text.charAt(start)!='\n')return List.of();
            var bytes=text.substring(0,start).getBytes(StandardCharsets.UTF_8);
            var digest=MessageDigest.getInstance("SHA-256").digest(bytes);
            return HexFormat.of().formatHex(digest).equalsIgnoreCase(row[2])?List.copyOf(runs):List.of();
        }catch(NumberFormatException|IndexOutOfBoundsException ex){return List.of();}
        catch(java.security.NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    static final class AbstractText extends JTextPane {
        final List<Run> runs;
        private Map<String,Color> palette=Map.of();
        AbstractText(String text,List<Run> runs){
            this.runs=runs;
            setBorder(new EmptyBorder(0,10,0,0));setEditable(false);
            setBackground(WHITE);setForeground(INK);setFont(NORMAL.deriveFont(15f*FONT_SCALE));
            setText(text);setCaretPosition(0);
            var spacing=new SimpleAttributeSet();
            StyleConstants.setLineSpacing(spacing,0.12f);
            StyleConstants.setSpaceBelow(spacing,2f*FONT_SCALE);
            getStyledDocument().setParagraphAttributes(0,text.length(),spacing,false);
        }
        private Color color(Run run){
            Color fill=palette.get(run.branch);
            if(fill==null&&run.branch.equals("讨论"))fill=palette.get("意义");
            if(fill==null&&run.branch.equals("意义"))fill=palette.get("讨论");
            return fill;
        }
        private static double linear(int v){
            double s=v/255d;
            return s<=.04045?s/12.92:Math.pow((s+.055)/1.055,2.4);
        }
        private static Color readable(Color fill){
            if(fill==null)return INK;
            Color c=new Color(fill.getRGB());
            // Preserve dark branch colors verbatim. Light fills retain the
            // original stripe, with a darker ink for contrast against white.
            while(.2126*linear(c.getRed())+.7152*linear(c.getGreen())+.0722*linear(c.getBlue())>1.05/4.5-.05)
                c=c.darker();
            return c;
        }
        void recolor(Map<String,Color> colors){
            if(palette.equals(colors))return;
            palette=Map.copyOf(colors);
            for(Run run:runs){
                var style=new SimpleAttributeSet();
                StyleConstants.setForeground(style,readable(color(run)));
                getStyledDocument().setCharacterAttributes(run.start,run.end-run.start,style,false);
            }
            repaint();
        }
        @Override protected void paintComponent(Graphics g){
            super.paintComponent(g);
            if(palette.isEmpty())return;
            try{
                for(Run r:runs){
                    Color fill=color(r);
                    if(fill==null)continue;
                    var first=modelToView2D(r.start);
                    var last=modelToView2D(r.end-1);
                    if(first==null||last==null)continue;
                    // Inline clauses share a line. Show one stripe per line.
                    int y=(int)first.getY();
                    if(first.getX()>getInsets().left+1)y=(int)first.getMaxY();
                    int h=(int)last.getMaxY()-y;
                    if(h>0){g.setColor(fill);g.fillRoundRect(0,y,3,h,3,3);}
                }
            }catch(BadLocationException ex){throw new AssertionError(ex);}
        }
    }
    static Map<String,Color> branchColors(NodeModel root,java.util.function.Function<NodeModel,Color> getFill){
        Map<String,Color> colors=new HashMap<>();
        if(root.getChildCount()==1&&"摘要".equals(root.getChildren().get(0).getText().strip()))
            root=root.getChildren().get(0);
        for(NodeModel node:root.getChildren()){
            String name=node.getText().strip();
            String branch=switch(name){
                case "引言","前言" -> "前言";
                case "研究方法","材料与方法","方法" -> "方法";
                case "研究结果","结果" -> "结果";
                case "讨论" -> "讨论";
                case "意义","研究意义","结论","讨论与意义" -> "意义";
                default -> "";
            };
            if(branch.isEmpty())continue;
            Color fill=getFill.apply(node);
            if(fill!=null&&fill.getAlpha()!=0)colors.put(branch,fill);
        }
        return colors;
    }
    private AbstractText translation;
    void syncAbstractColors(NodeModel selected){
        if(translation==null||!SwingUtilities.isDescendingFrom(translation,paper)||current==null||!current.hasTranslation())return;
        var root=selected.getMap().getRootNode();
        if(root==null)return;
        var mode=Controller.getCurrentController()==null?null:Controller.getCurrentModeController();
        var styles=mode==null?null:NodeStyleController.getController(mode);
        translation.recolor(branchColors(root,n->styles==null?NodeStyleModel.getBackgroundColor(n):
            styles.getBackgroundColor(n,StyleOption.FOR_UNSELECTED_NODE)));
    }
    private static JPanel note(String label,JTextComponent area){
        JPanel unit=new JPanel(new BorderLayout(0,7));unit.setBackground(WHITE);
        unit.setAlignmentX(0f);
        JLabel badge=label(label,13,true,ACCENT);
        unit.add(badge,BorderLayout.NORTH);
        unit.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0,3,0,0,new Color(0x9ED1C6)),new EmptyBorder(12,15,12,15)));
        unit.add(area,BorderLayout.CENTER);
        return unit;
    }
    private static JTextArea plainText(String txt,boolean serif){
        JTextArea area=new JTextArea(txt);area.setWrapStyleWord(true);area.setLineWrap(true);
        area.setEditable(false);area.setBorder(null);area.setBackground(WHITE);area.setForeground(INK);
        area.setFont(serif?new Font(Font.SERIF,Font.PLAIN,Math.round(17*FONT_SCALE)):NORMAL.deriveFont(15f*FONT_SCALE));
        area.setCaretPosition(0);
        return area;
    }
    private void details(String label,String text,boolean serif,int width){
        if(text==null||text.isBlank())return;
        addNote(label,plainText(text,serif),width);
    }
    private void addNote(String label,JTextComponent a,int width){
        JPanel p=note(label,a);
        a.setSize(Math.max(120,width-40),Short.MAX_VALUE);
        int h=a.getPreferredSize().height+Math.round(55*FONT_SCALE);
        p.setPreferredSize(new Dimension(width,h));p.setMaximumSize(new Dimension(width,h));p.setMinimumSize(new Dimension(width,h));
        paper.add(p);paper.add(Box.createVerticalStrut(10));
    }
    PaperPanel(){
        super(new BorderLayout());setMinimumSize(new Dimension(Math.min(445,Workspace.u(346)),240));setBackground(WHITE);
        setPreferredSize(new Dimension(545,650));
        JPanel header=box(WHITE);header.setBorder(new EmptyBorder(11,13,5,13));
        JPanel line=new JPanel(new BorderLayout());line.setBackground(WHITE);line.add(type,BorderLayout.WEST);line.add(open,BorderLayout.EAST);
        line.setAlignmentX(0);
        pair.add(beforeFigure);pair.add(afterFigure);pair.add(open);
        line.add(pair,BorderLayout.EAST);header.add(line);
        beforeFigure.setVisible(false);afterFigure.setVisible(false);
        header.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0,0,1,0,Workspace.HAIR),new EmptyBorder(7,12,7,12)));
        title.setFont(NORMAL.deriveFont(Font.BOLD,16f*FONT_SCALE));title.setForeground(INK);title.setEditable(false);title.setBackground(WHITE);
        title.setLineWrap(true);title.setWrapStyleWord(true);title.setBorder(new EmptyBorder(4,2,0,0));
        title.setAlignmentX(0);header.add(title);header.add(Box.createVerticalStrut(7));
        overlay.setSelected(true);
        overlay.addActionListener(e->{overlay.setSelected(!overlay.isSelected());render(false);});
        counter.addActionListener(e->pageDialog());percent.addActionListener(e->zoomTo(1,null));
        pages.setAlignmentX(0);zoomer.setAlignmentX(0);
        for(Component b:new Component[]{back,full,prev,counter,next})pages.add(b);
        for(Component b:new Component[]{minus,percent,plus,fit,overlay})zoomer.add(b);
        readerControls.setLayout(new GridLayout(2,1,3,0));readerControls.setAlignmentX(0);
        readerControls.add(pages);readerControls.add(zoomer);
        pages.setLayout(new FlowLayout(FlowLayout.LEFT,3,1));zoomer.setLayout(new FlowLayout(FlowLayout.LEFT,3,1));
        header.add(readerControls);
        title.setBorder(new EmptyBorder(4,5,4,5));
        addComponentListener(new ComponentAdapter(){public void componentResized(ComponentEvent e){layoutReader();}});
        sections.setBackground(WHITE);sections.setAlignmentX(0f);
        sections.setBorder(new EmptyBorder(4,3,6,3));
        for(String text:List.of("整图","结果解读","原图注","对应正文")){
            JButton tab=button(text,"滚动至"+text);
            tab.setFont(NORMAL.deriveFont(12f*FONT_SCALE));
            tab.setMargin(new Insets(5,2,5,2));
            tab.addActionListener(e->jump(text));tabs.put(text,tab);sections.add(tab);
        }
        sections.setVisible(false);header.add(sections);add(header,BorderLayout.NORTH);
        paper.setBorder(new EmptyBorder(14,14,20,14));scroll.setBorder(null);scroll.getViewport().setBackground(SOFT);
        scroll.getVerticalScrollBar().setUnitIncrement(32);scroll.getHorizontalScrollBar().setUnitIncrement(30);
        add(scroll,BorderLayout.CENTER);
        back.addActionListener(e->focus());full.addActionListener(e->pageAt(page));prev.addActionListener(e->pageAt(page-1));next.addActionListener(e->pageAt(page+1));
        plus.addActionListener(e->zoom(1.22));minus.addActionListener(e->zoom(1/1.22));fit.addActionListener(e->zoomTo(1,null));
        open.addActionListener(e->choose());
        scroll.addMouseWheelListener(e->{
            if(e.isControlDown()){
                e.consume();zoomTo(zoom*Math.pow(1.12,-e.getPreciseWheelRotation()),SwingUtilities.convertPoint(scroll,e.getPoint(),scroll.getViewport()));
            }
        });
        scroll.getViewport().addChangeListener(e->syncSection());
        resize=new javax.swing.Timer(150,e->{if(!visible.isEmpty())render(false);});resize.setRepeats(false);
        scroll.getViewport().addComponentListener(new ComponentAdapter(){int w;
          public void componentResized(ComponentEvent e){int n=e.getComponent().getWidth();if(Math.abs(n-w)>4){w=n;if(!worker.isShutdown())resize.restart();}}});
        message("PDF 阅读","选中导图中的文字或图号查看对应证据。也可手动打开本机 PDF。");
    }
    void wireFigures(Runnable before,Runnable after){
        beforeFigure.addActionListener(e->before.run());afterFigure.addActionListener(e->after.run());
    }
    void figureState(boolean show,boolean prev,boolean next){
        beforeFigure.setVisible(show);afterFigure.setVisible(show);beforeFigure.setEnabled(prev);afterFigure.setEnabled(next);
    }
    private void layoutReader(){
        int w=getWidth();
        int col=w>Workspace.u(593)?2:1;
        boolean slim=w<Workspace.u(337);
        String style=col+":"+slim;
        if((!style.equals(lastLayout)||current!=null&&current.abstractView())&&!title.getText().isEmpty())heading(title.getText());
        if(!style.equals(lastLayout)){
            lastLayout=style;
            readerControls.setLayout(new GridLayout(col==2?1:2,col,4,1));
            fit.setVisible(!slim);
            sections.setLayout(new GridLayout(slim?2:1,slim?2:4,4,4));
            beforeFigure.setText(slim?"‹ 图":"上一图");afterFigure.setText(slim?"图 ›":"下一图");
            for(JButton btn:List.of(back,full,prev,next,counter,minus,percent,plus,overlay,open,beforeFigure,afterFigure))
                btn.setFont(Workspace.font(slim?11:13,false));
            readerControls.revalidate();sections.revalidate();
        }
    }
    private void pageDialog(){
        if(book==null||book.files.get(sid)==null)return;
        int max=book.files.get(sid).pages;
        String input=JOptionPane.showInputDialog(this,"输入页码（1–"+max+"）",Integer.toString(page));
        if(input==null)return;
        try{
            int n=Integer.parseInt(input.trim());
            if(n>0&&n<=max){pageAt(n);return;}
        }catch(NumberFormatException ignored){}
        JOptionPane.showMessageDialog(this,"页码应在 1 到 "+max+" 之间。","页码无效",JOptionPane.INFORMATION_MESSAGE);
    }
    private void highlightTab(String name){
        here=name;
        for(var pair:tabs.entrySet())on(pair.getValue(),pair.getKey().equals(name));
    }
    private void syncSection(){
        if(tracking||original||current==null||visible.isEmpty())return;
        Rectangle view=scroll.getViewport().getViewRect();
        if(view.isEmpty())return;
        Zone z=null;
        if(sections.isVisible()&&!sectionAt.isEmpty()){
            int end=Math.max(0,paper.getHeight()-view.height);
            String target="整图";
            for(var pair:sectionAt.entrySet()){
                if(pair.getValue().getY()<=view.y+Math.min(90,view.height/5)||end>0&&view.y>=end-1)target=pair.getKey();
            }
            if(!target.equals(here))highlightTab(target);
            if(target.equals("结果解读"))z=sectionSource.get(target);
        }
        // Tabs point to the first occurrence. The page controls follow the most visible sheet.
        int best=0;
        for(Component component:paper.getComponents()){
            if(!(component instanceof Surface surface))continue;
            Rectangle shown=view.intersection(surface.getBounds());
            if(!shown.isEmpty()&&shown.height>best){
                best=shown.height;z=surface.s.z;
            }
        }
        if(z!=null&&current.abstractView()&&z.sid.equals("Card"))z=current.primary();
        if(z!=null&&(page!=z.page||!sid.equals(z.sid))){
            sid=z.sid;page=z.page;update();
        }
    }
    private void pin(String name,Component c,Zone source){
        sectionAt.putIfAbsent(name,c);sectionSource.putIfAbsent(name,source);
    }
    private void jump(String name){
        Component first=sectionAt.get(name);Zone z=sectionSource.get(name);
        if(first==null||z==null||original||current==null||!first.isShowing())return;
        tracking=true;highlightTab(name);
        sid=z.sid;page=z.page;update();
        int bottom=Math.max(0,paper.getHeight()-scroll.getViewport().getHeight());
        scroll.getViewport().setViewPosition(new Point(0,Math.min(bottom,Math.max(0,first.getY()-10))));
        tracking=false;
    }
    private boolean structuredNotes(int width){
        JPanel group=ReadingNotes.create(current.notes,width);
        if(group==null)return false;
        paper.add(group);
        paper.add(Box.createVerticalStrut(10));
        return true;
    }
    private void explain(int width,Zone z){
        if(current.notes.isBlank() && current.desc.isBlank())return;
        int i=paper.getComponentCount();
        if(current.mode.equals("整图定位")){
            if(!structuredNotes(width)){
                String[] parts=current.notes.split("\\n\\n");
                for(String part:parts){
                    int sep=part.indexOf('\n');
                    if(parts.length>1 && sep>0 && sep<30)details(part.substring(0,sep),part.substring(sep+1),false,width);
                    else details("结果解读",part,false,width);
                }
            }
            details("读图说明",current.desc,false,width);
        }else{
            details("组图导读",current.notes,false,width);
        }
        if(paper.getComponentCount()>i)pin("结果解读",paper.getComponent(i),z);
    }
    private void zoom(double f){zoomTo(zoom*f,null);}
    private void zoomTo(double v,Point pt){
        if(visible.isEmpty())return;
        double before=zoom;zoom=Math.max(.55,Math.min(3.5,v));
        if(Math.abs(zoom-before)<.001)return;
        var port=scroll.getViewport();
        Point old=port.getViewPosition();
        int y=pt!=null?pt.y:port.getHeight()/2;
        int x=pt!=null?pt.x:port.getWidth()/2;
        int node=-1;double rel=0;
        for(int i=0;i<paper.getComponentCount();i++){
            Component c=paper.getComponent(i);
            if(c.getY()<=old.y+y && c.getHeight()>0){node=i;rel=(old.y+y-c.getY())/(double)c.getHeight();}
        }
        pendingAnchor=node;anchorOffset=rel;anchorY=y;anchorX=zoom==1?0:(int)Math.round((old.x+x)*zoom/before-x);
        render(false);
    }
    private double anchorOffset;
    private int anchorX,anchorY;
    private int available(){return Math.max(230,scroll.getViewport().getWidth()-36);}
    private void message(String status,String text){
        tracking=true;
        sectionAt.clear();sectionSource.clear();
        tabs.values().forEach(b->b.setEnabled(false));
        translation=null;paper.removeAll();details(status,text,false,available());paper.revalidate();paper.repaint();
        tracking=false;
        if(visible.isEmpty())sections.setVisible(false);
    }
    private void update(){
        Source f=book==null?null:book.files.get(sid);
        boolean ok=f!=null&&!visible.isEmpty();
        prev.setEnabled(ok&&page>1);next.setEnabled(ok&&page<f.pages);
        full.setEnabled(ok&&!original);back.setEnabled(manual?map!=null:current!=null&&!current.zones.isEmpty());
        for(AbstractButton b:List.of(minus,plus,fit,overlay,counter,percent))b.setEnabled(ok);
        overlay.setEnabled(ok && !current.abstractView());
        minus.setEnabled(ok&&zoom>.55);plus.setEnabled(ok&&zoom<3.5);
        overlay.setVisible(current==null || !current.abstractView());
        on(back,ok&&!original&&!manual);on(full,ok&&original);
        layoutReader();
        counter.setText(ok?page+" / "+f.pages:"—");
        percent.setText(zoomLabel(zoom));
        type.setText(!ok?"论文阅读":(manual?"本机 PDF":sid.equals("S1")?"主文":"补充材料")+"   /   "+(original?"原始页":current.mode));
    }
    private void heading(String s){
        String t=s.replace('\n',' ').strip();title.setText(t);title.setToolTipText(t);
        boolean overview=current!=null&&current.abstractView();
        int w=Math.max(getWidth()-45,250);
        int lines=Math.min(3,Math.max(1,(int)Math.ceil(title.getFontMetrics(title.getFont()).stringWidth(t)/(double)(w*.92))));
        int h=lines*title.getFontMetrics(title.getFont()).getHeight()+12;
        if(overview){
            title.setPreferredSize(null);
            title.setSize(w,Short.MAX_VALUE);
            h=title.getPreferredSize().height+4;
        }
        title.setMinimumSize(new Dimension(100,overview?h:30));
        title.setMaximumSize(new Dimension(9000,h));title.setPreferredSize(new Dimension(278,h));title.setCaretPosition(0);
        title.getParent().invalidate();
        revalidate();
    }
    private static double[] rect(String a){
        double[] v=Arrays.stream(a.split(",")).mapToDouble(Double::parseDouble).toArray();
        if(v.length!=4 || !Arrays.stream(v).allMatch(d->d>=0&&d<=1) || v[2]<=v[0] || v[3]<=v[1])throw new IllegalArgumentException("定位坐标无效");
        return v;
    }
    // A portable path is relative to the descriptor in 图版, never to the working directory.
    private static Path pdfPath(Path table, String raw) throws IOException {
        if(raw.isBlank() || !raw.toLowerCase(Locale.ROOT).endsWith(".pdf"))
            throw new IOException("定位表中的 PDF 文件名无效。");
        String portable=raw.replace('\\','/');
        boolean drive=portable.matches("(?i)^[a-z]:/.*");
        if(portable.startsWith("/") || portable.indexOf(':',drive ? 2 : 0)>=0)
            throw new IOException("定位表只支持本地 PDF 的相对路径或完整盘符路径。");
        try {
            Path part=Path.of(portable);
            if(drive != part.isAbsolute() || (!drive && part.getRoot()!=null))
                throw new IOException("定位表中的 PDF 路径格式不正确。");
            return (drive ? part : table.toAbsolutePath().getParent().resolve(part)).normalize();
        } catch(InvalidPathException ex) {
            throw new IOException("定位表中的 PDF 路径含有无效字符。",ex);
        }
    }
    private static Library load(Path source) throws IOException{
        String stem=source.getFileName().toString().replaceFirst("(?i)\\.mm$","");
        Path file=source.getParent().resolve("图版").resolve(stem+".阅读定位.tsv");
        if(!Files.isRegularFile(file))return new Library(Map.of(),Map.of());
        Map<String,Source> files=new HashMap<>();Map<String,Entry> entries=new HashMap<>();
        Map<String,String[]> abstractKeys=new HashMap<>();
        try(BufferedReader in=Files.newBufferedReader(file,StandardCharsets.UTF_8)){
            String h=in.readLine();
            if(h==null||!h.startsWith("PaperMap\t1\t"))throw new IOException("无法识别定位表");
            String line;
            while((line=in.readLine())!=null){
                String[] col=line.split("\t",-1);
                if(col[0].equals("D")){
                    if(col.length != 5 || !col[3].matches("(?i)[0-9a-f]{64}"))
                        throw new IOException("定位表中原件记录不完整，请检查 PDF 校验值。");
                    Path pdf=pdfPath(file, col[4]);
                    files.put(col[1],new Source(col[1],Integer.parseInt(col[2]),col[3],pdf));
                }else if(col[0].equals("A")&&col.length==4){
                    abstractKeys.put(col[1],col);
                }else if(col[0].equals("N")){
                    List<Zone> list=new ArrayList<>();
                    for(String region:col[6].split("~")){
                        if(region.isBlank())continue;
                        String[] parts=region.split("\\|",-1);List<double[]> boxes=new ArrayList<>();
                        if(!parts[4].isEmpty())for(String s:parts[4].split(";"))boxes.add(rect(s));
                        Source f=files.get(parts[0]);int p=Integer.parseInt(parts[1]);
                        if(f==null||p<1||p>f.pages)throw new IOException("页码与原文不符");
                        list.add(new Zone(f.id,p,rect(parts[2]),parts[3],boxes));
                    }
                    entries.put(col[1],new Entry(col[2],col[3],col[4],readingText(col[3],col[5].replace("\\n","\n")),
                        List.copyOf(list),col[7].replace("\\n","\n")));
                }
            }
        }
        return new Library(files,entries,abstractKeys);
    }
    void clearSelection(){
        if(worker.isShutdown())return;
        resize.stop();workId++;libraryId++;
        map=null;last="";labelText="";book=null;current=null;visible=List.of();
        manual=false;original=false;sid="";page=1;zoom=DEFAULT_ZOOM;
        resume.clear();pendingAnchor=-1;here="整图";
        figureState(false,false,false);
        update();heading("打开导图，点选节点");
        message("PDF 阅读","选中导图中的文字或图号查看对应证据。也可手动打开本机 PDF。");
        worker.execute(this::clear);
    }
    void select(File file,String id,String text){
        if(worker.isShutdown())return;
        if(last!=null && !last.isEmpty() && !manual && !original && sections.isVisible())resume.put(last,here);
        if(!Objects.equals(file,map))resume.clear();
        last=id;labelText=text;
        if(!Objects.equals(file,map)||(file==null&&book==null)){
            map=file;book=null;current=null;manual=false;visible=List.of();workId++;int stamp=++libraryId;
            update();heading("正在读取本地索引");message("论文阅读","正在准备文献视图…");
            worker.execute(()->{
                clear();
                if(stamp!=libraryId)return;
                try{
                    Library data=file==null?new Library(Map.of(),Map.of()):load(file.toPath().toAbsolutePath());
                    SwingUtilities.invokeLater(()->{if(stamp==libraryId){book=data;bind();}});
                }catch(Exception ex){failure(stamp,ex);}
            });
        }else if(book!=null&&!manual)bind();
    }
    private void bind(){
        current=book.entries.get(last);zoom=DEFAULT_ZOOM;
        if(current!=null){heading(current.title);focus();here=resume.getOrDefault(last,"整图");}
        else{
            workId++;visible=List.of();update();heading("论文阅读");
            message("当前节点未定位","可用“打开 PDF”阅读本地文档。若已生成阅读定位表，请将图版目录与导图保存在一起。");
        }
    }
    private void focus(){
        if(current==null)return;
        if(manual){manual=false;File f=map;map=null;select(f,last,labelText);return;}
        original=false;zoom=DEFAULT_ZOOM;visible=current.zones;here="整图";
        if(!visible.isEmpty()){Zone z=current.primary();sid=z.sid;page=z.page;}
        render(true);
    }
    private void pageAt(int n){
        if(current==null||book==null||!book.files.containsKey(sid)||n<1||n>book.files.get(sid).pages)return;
        page=n;original=true;
        List<double[]> marks=new ArrayList<>();String type="";
        for(Zone z:current.zones)if(z.sid.equals(sid)&&z.page==n){marks.addAll(z.marks);type=z.type;}
        visible=List.of(new Zone(sid,n,ALL,type,marks));render(true);
    }
    private void failure(int stamp,Exception ex){
        SwingUtilities.invokeLater(()->{if(stamp==libraryId){heading("无法载入资料");message("请检查定位表或 PDF",ex.getMessage()==null?"格式不支持":ex.getMessage());}});
    }
    private void choose(){
        int opened=libraryId;
        JFileChooser chooser=new JFileChooser(map==null?null:map.getParentFile());
        chooser.setFileFilter(new FileNameExtensionFilter("PDF 文件","pdf"));
        if(chooser.showOpenDialog(this)!=JFileChooser.APPROVE_OPTION||opened!=libraryId||worker.isShutdown())return;
        File picked=chooser.getSelectedFile();workId++;int stamp=++libraryId;
        worker.execute(()->{
            if(stamp!=libraryId)return;
            try{
                PDDocument doc=Loader.loadPDF(picked);
                clear();docs.put("USER",doc);int count=doc.getNumberOfPages();
                SwingUtilities.invokeLater(()->{
                    if(stamp!=libraryId)return;
                    book=new Library(Map.of("USER",new Source("USER",count,"",picked.toPath())),Map.of());
                    manual=true;zoom=DEFAULT_ZOOM;sid="USER";heading(picked.getName());
                    current=new Entry("原始页",picked.getName(),"","",List.of(),"");
                    pageAt(1);back.setEnabled(map!=null);
                });
            }catch(Exception ex){failure(stamp,ex);}
        });
    }
    private static String sha(Path f) throws Exception {
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        try(InputStream in=Files.newInputStream(f)){
            byte[] buf=new byte[65536];int n;while((n=in.read(buf))>0)md.update(buf,0,n);
        }
        return HexFormat.of().formatHex(md.digest());
    }
    private BufferedImage raster(Source f,int page) throws Exception{
        String k=f.id+"."+page;
        if(cache.containsKey(k))return cache.get(k);
        PDDocument doc=docs.get(f.id);
        if(doc==null){
            if(!Files.isRegularFile(f.file))throw new IOException("原文暂不可用。检查文献库盘符和 PDF 路径。");
            if(!sha(f.file).equalsIgnoreCase(f.sha))throw new IOException("PDF 与定位记录的版本不一致，请重新核对。");
            doc=Loader.loadPDF(f.file.toFile());
            if(doc.getNumberOfPages()!=f.pages){doc.close();throw new IOException("PDF 页数不符");}
            docs.put(f.id,doc);
        }
        PDFRenderer renderer=new PDFRenderer(doc);
        float width=doc.getPage(page-1).getCropBox().getWidth();
        float points=Math.max(width,doc.getPage(page-1).getCropBox().getHeight());
        BufferedImage pageImage=renderer.renderImage(page-1,Math.min(3.3f,3100f/points));
        cache.put(k,pageImage);
        return pageImage;
    }
    private void render(boolean top){
        int token=++workId;update();
        boolean linked=!original&&current!=null&&current.mode.startsWith("整图")&&visible.stream().anyMatch(s->s.type.startsWith("C"));
        if(top)pendingAnchor=-1;
        sections.setVisible(linked);
        if(visible.isEmpty()){
            if(current!=null)message(current.desc,current.notes.isEmpty()?"请展开对应的证据或图表节点。":current.notes);
            return;
        }
        List<Zone> frames=visible;Library active=book;
        if(top)message("正在定位","正在读取 PDF 原页…");
        worker.execute(()->{
            if(token!=workId)return;
            try{
                List<Sheet> shots=new ArrayList<>();
                for(Zone z:frames){
                    if(token!=workId)return;
                    shots.add(new Sheet(z,raster(active.files.get(z.sid),z.page)));
                }
                SwingUtilities.invokeLater(()->{if(token==workId)display(shots,top);});
            }catch(Exception ex){
                SwingUtilities.invokeLater(()->{if(token==workId)message("无法显示原文",String.valueOf(ex.getMessage()));});
            }
        });
    }
    private void display(List<Sheet> shots,boolean top){
        Point old=scroll.getViewport().getViewPosition();
        tracking=true;translation=null;paper.removeAll();int width=available();
        sectionAt.clear();sectionSource.clear();
        boolean linked=sections.isVisible();
        boolean overview=!original && current.abstractView();
        for(Sheet s:shots){
            Zone z=s.z;
            String label=(z.sid.equals("S1")?"主文":z.sid.equals("S2")?"补充材料":"PDF")+"   ·   第 "+z.page+" 页";
            if(overview)label=z.sid.equals("Card")?"文献信息":"摘要原文   ·   "+label;
            String part=z.type.startsWith("C")?"原图注":z.type.startsWith("R")?"对应正文":"整图";
            if(linked){
                String head=switch(z.type){
                    case "C" -> "作者原图注";
                    case "C2" -> "作者原图注 · 多个子图共用";
                    case "R" -> "对应正文";
                    case "R2" -> "正文续页或上文";
                    default -> "完整组图";
                };
                label=head+"   /   "+label;
            }
            if(!overview&&!z.marks.isEmpty()&&overlay.isSelected()&&z.type.equals("B"))label+="     橙框为所选子图";
            JLabel cap=label(label,12,true,DIM);cap.setAlignmentX(0f);paper.add(cap);paper.add(Box.createVerticalStrut(6));
            if(linked)pin(part,cap,z);
            Surface surface=new Surface(s,width,zoom);surface.setAlignmentX(0);paper.add(surface);
            paper.add(Box.createVerticalStrut(12));
            if(linked && part.equals("整图") && !sectionAt.containsKey("结果解读"))explain(width,z);
        }
        if(linked){
            for(var pair:tabs.entrySet()){
                pair.getValue().setEnabled(sectionAt.containsKey(pair.getKey()));
                on(pair.getValue(),here.equals(pair.getKey()));
            }
        }
        if(!original&&!linked){
            if(current.mode.equals("整图定位"))details("子图说明",current.desc,false,width);
            if(current.mode.equals("附表"))details("表格说明",current.desc,false,width);
            boolean hasReading=current.mode.equals("附表")||current.mode.equals("整图定位");
            if(current.hasTranslation()){
                String text=current.notes.substring("中文摘要\n".length());
                var runs=abstractRuns(text,book.abstractKeys.get(last));
                if(runs.isEmpty())details("中文摘要",text,false,width);
                else{
                    translation=new AbstractText(text,runs);
                    addNote("中文摘要",translation,width);
                }
            }else if(!hasReading || !structuredNotes(width))
                details("核读说明",current.notes,false,width);
            if(current.mode.equals("整图"))details("作者原图注",current.quote,true,width);
            if(current.mode.equals("整图定位"))details("英文图注与原文摘录",current.quote,true,width);
        }
        paper.add(Box.createVerticalGlue());
        paper.revalidate();paper.repaint();
        int displayed=workId;
        SwingUtilities.invokeLater(()->{
            if(displayed!=workId)return;
            if(top&&linked&&!here.equals("整图")&&sectionAt.containsKey(here)){
                jump(here);tracking=false;return;
            }
            if(pendingAnchor>=0&&pendingAnchor<paper.getComponentCount()&&!top){
                Component unit=paper.getComponent(pendingAnchor);
                int y=(int)(unit.getY()+anchorOffset*unit.getHeight()-anchorY);
                var port=scroll.getViewport();
                port.setViewPosition(new Point(Math.max(0,Math.min(anchorX,paper.getWidth()-port.getWidth())),Math.max(0,Math.min(y,paper.getHeight()-port.getHeight()))));
                pendingAnchor=-1;
            }else if(top)scroll.getViewport().setViewPosition(new Point());
            else scroll.getViewport().setViewPosition(old);
            tracking=false;
            syncSection();
        });
    }
    final class Surface extends JComponent {
        final Sheet s;
        Surface(Sheet s,int width,double zoom){
            this.s=s;double[] a=s.z.clip;
            int w=(int)Math.round(width*zoom);
            double ratio=(a[3]-a[1])*s.image.getHeight()/((a[2]-a[0])*s.image.getWidth());
            Dimension d=new Dimension(w,(int)Math.ceil(w*ratio));setPreferredSize(d);setMinimumSize(d);setMaximumSize(d);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText("双击切换定位与原始页");
            addMouseListener(new MouseAdapter(){public void mouseClicked(MouseEvent e){
                if(e.getClickCount()!=2||getParent()!=paper||current==null)return;
                if(original&&!manual){focus();return;}
                Zone z=current.abstractView()&&s.z.sid.equals("Card")?current.primary():s.z;
                sid=z.sid;pageAt(z.page);
            }});
        }
        protected void paintComponent(Graphics g){
            Graphics2D gg=(Graphics2D)g.create();
            gg.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            gg.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            double[] a=s.z.clip;int iw=s.image.getWidth(),ih=s.image.getHeight();
            gg.drawImage(s.image,0,0,getWidth(),getHeight(),(int)Math.round(a[0]*iw),(int)Math.round(a[1]*ih),(int)Math.round(a[2]*iw),(int)Math.round(a[3]*ih),null);
            double sx=getWidth()/(a[2]-a[0]),sy=getHeight()/(a[3]-a[1]);
            if(overlay.isSelected() && !current.abstractView())for(Zone markZone:(original?current.zones:List.of(s.z))){
              if(!markZone.sid.equals(s.z.sid)||markZone.page!=s.z.page)continue;
              for(double[] r:markZone.marks){
                double x=(r[0]-a[0])*sx,y=(r[1]-a[1])*sy,w=(r[2]-r[0])*sx,h=(r[3]-r[1])*sy;
                if(markZone.type.equals("B")){
                    gg.setColor(new Color(0xE56721));gg.setStroke(new BasicStroke(2.7f));
                    gg.draw(new Rectangle2D.Double(x-1,y-1,w+2,h+2));
                }else{
                    gg.setColor(new Color(255,211,25,96));gg.fill(new Rectangle2D.Double(x,y,w,h));
                }
            }
            }
            gg.dispose();
        }
    }
    private void clear(){cache.clear();for(PDDocument d:docs.values())try{d.close();}catch(IOException ignored){}docs.clear();}
    void close(){clearSelection();worker.shutdown();}
}
