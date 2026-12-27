package local.papermap;

import java.util.List;
import java.awt.Color;
import org.freeplane.features.nodestyle.NodeStyleModel;
import org.freeplane.features.map.MapModel;
import org.freeplane.features.map.NodeModel;

/** Use real Freeplane nodes without opening a window or loading any user files. */
public final class NavigationSmoke {
    static NodeModel add(NodeModel parent,String text,String id){
        NodeModel node=new NodeModel(text,parent.getMap());
        node.setID(id);
        parent.insert(node);
        return node;
    }
    static void check(boolean result,String label){
        if(!result)throw new AssertionError(label);
    }
    static void abstractColors(NodeModel root,NodeModel result){
        try{
            String original="甲\n乙𠮷\n丙丁";
            String digest=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(original.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            String[] key={"A","root",digest,"前言:2,结果:3,讨论:1,意义:1"};
            String text=original+"\n图例";
            String legend="主题色粗框表示摘要直接陈述，灰色细框表示正文补充。等级只针对该条表述，详见节点备注。";
            check(PaperPanel.readingText("title","中文摘要\n"+original+"\n"+legend).equals("中文摘要\n"+original),"hide legacy legend");
            check(PaperPanel.readingText("结果",legend+"\n发现").equals("发现"),"keep result content");
            check(PaperPanel.readingText("证据","保留\n"+legend).endsWith(legend),"unrelated notes intact");
            var runs=PaperPanel.abstractRuns(text,key);
            check(runs.size()==4&&runs.get(2).start()==6,"Unicode and trailing legend");
            check(PaperPanel.abstractRuns(text,null).isEmpty()&&PaperPanel.abstractRuns("尾"+text,key).isEmpty(),"legacy and stale roles");
            check(PaperPanel.abstractRuns(text,new String[]{"A","id",digest,"方法:1000"}).isEmpty(),"invalid bounds");
            var pane=new PaperPanel.AbstractText(text,runs);
            var intro=root.getChildren().stream().filter(n->n.getText().equals("前言")).findFirst().orElseThrow();
            var meaning=root.getChildren().stream().filter(n->n.getText().equals("意义")).findFirst().orElseThrow();
            NodeStyleModel.setBackgroundColor(intro,Color.BLUE);
            NodeStyleModel.setBackgroundColor(result,new Color(0x5F257F));
            NodeStyleModel.setBackgroundColor(meaning,new Color(0x874212));
            NodeStyleModel.setBackgroundColor(add(result,"details","CHILD"),Color.GRAY);
            pane.recolor(PaperPanel.branchColors(root,NodeStyleModel::getBackgroundColor));
            java.util.function.IntFunction<Color> ink=pos->javax.swing.text.StyleConstants.getForeground(
                pane.getStyledDocument().getCharacterElement(pos).getAttributes());
            check(ink.apply(0).equals(Color.BLUE)&&ink.apply(2).equals(new Color(0x5F257F)),"branch fills, not child grades");
            check(ink.apply(6).equals(ink.apply(7))&&ink.apply(9).equals(PaperPanel.INK),"discussion fallback and neutral legend");
            pane.select(0,4);String selected=pane.getSelectedText();
            var discussion=add(root,"讨论","DISCUSSION");
            NodeStyleModel.setBackgroundColor(discussion,new Color(0x822431));
            NodeStyleModel.setBackgroundColor(result,new Color(0x223344));
            pane.recolor(PaperPanel.branchColors(root,NodeStyleModel::getBackgroundColor));
            check(ink.apply(0).equals(Color.BLUE)&&ink.apply(2).equals(new Color(0x223344))&&
                ink.apply(6).equals(new Color(0x822431))&&ink.apply(7).equals(new Color(0x874212)),"live palette");
            check(pane.getSelectedText().equals(selected)&&pane.getText().equals(text)&&!pane.isEditable(),"selectable text");
            NodeStyleModel.setBackgroundColor(result,Color.YELLOW);
            pane.recolor(PaperPanel.branchColors(root,NodeStyleModel::getBackgroundColor));
            check(ink.apply(2).getRed()<160&&!ink.apply(2).equals(PaperPanel.INK),"light branch contrast");
        }catch(Exception ex){throw new AssertionError(ex);}
        System.out.println("PASS: reviewed abstract clauses, live branch edits, contrast, fallback and selection");
    }
    public static void main(String[] args) throws Exception{
        MapModel model=new MapModel(null,null,null);
        NodeModel root=new NodeModel("paper",model);
        model.setRoot(root);
        NodeModel a=add(root,"needle","A");
        check(Workspace.searchNodes(model,"needle").equals(List.of(a)),"first hit");
        a.setText("renamed");
        check(Workspace.searchNodes(model,"needle").isEmpty(),"stale hit");
        NodeModel b=add(root,"needle","B");
        check(Workspace.searchNodes(model,"needle").equals(List.of(b)),"edited search");
        NodeModel big=add(b,"Fig. 3","ID_P3000000000");
        NodeModel second=add(b,"Fig. 2","ID_P12");
        NodeModel first=add(b,"Fig. 1","ID_P2");
        check(Workspace.figureNodes(model).equals(List.of(first,second,big)),"numeric figure order");
        first.setText("ordinary");
        check(Workspace.figureNodes(model).equals(List.of(second,big)),"figure rename");
        root.remove(1);
        check(!Workspace.attached(model,second)&&Workspace.figureNodes(model).isEmpty(),"detached subtree");
        a.insert(b);
        check(Workspace.attached(model,second)&&Workspace.figureNodes(model).size()==2,"moved subtree");
        NodeModel results=add(root,"结果","R");
        check(Workspace.paperResults(root)==null,"ordinary map");
        add(root,"前言","INTRO");add(root,"方法","METHOD");add(root,"意义","IMPACT");
        check(Workspace.paperResults(root)==results,"direct layout");
        javax.swing.SwingUtilities.invokeAndWait(()->abstractColors(root,results));
        NodeModel legacy=new NodeModel("legacy",model);
        NodeModel abs=add(legacy,"摘要","ABS");
        NodeModel oldResults=add(abs,"结果","OLD_RESULT");
        check(Workspace.paperResults(legacy)==oldResults,"legacy layout");
        System.out.println("PASS: edited search, moved subtrees, long figure IDs and both paper layouts");
    }
}
