package local.papermap;

import java.util.List;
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
    public static void main(String[] args){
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
        NodeModel legacy=new NodeModel("legacy",model);
        NodeModel abs=add(legacy,"摘要","ABS");
        NodeModel oldResults=add(abs,"结果","OLD_RESULT");
        check(Workspace.paperResults(legacy)==oldResults,"legacy layout");
        System.out.println("PASS: edited search, moved subtrees, long figure IDs and both paper layouts");
    }
}
