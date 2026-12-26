package local.papermap;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/** Compact, selectable text for structured annotations. No HTML is loaded from the index. */
final class ReadingNotes {
    private ReadingNotes() {}
    private static final String[] LABELS = {
        "研究目的|关键现象|现象描述|精炼的现象描述|目的与现象|图中发现|直接观察|实际观察|观察|数据|分母",
        "生物学解释|科学解释|领域解释|跨图联读|跨图联合解读|他人解读|参考他人解读|解释与联读|作者解释|读图|统计|分析|画法",
        "独立判断|独立科研判断|科研借鉴|判断与借鉴|证据边界|解释边界|边界|限制|局限|借鉴"
    };
    private static final Color[] INK = {new Color(0x076058), new Color(0x254F81), new Color(0x6C4177)};
    private static final Color[] TINT = {new Color(0xEFF8F5), new Color(0xF0F5FB), new Color(0xF7F2F8)};
    private static final Color[] RULE = {new Color(0x42968A), new Color(0x6087B9), new Color(0x9A76A6)};
    // Accept both label + ideographic space + text and the original label-on-its-own-line format.
    private static final Pattern LABEL = Pattern.compile(
        "(?m)^\\h*(?:【|\\*\\*)?(?:("+LABELS[0]+")|("+LABELS[1]+")|("+LABELS[2]+"))"
        + "(?:】|\\*\\*|(?=\\h|[:：]|$))\\h*[:：]?\\h*");
    private record Item(int group, String label, String text) {}

    private static void add(List<Item> items, int group, String label, String body) {
        String value=body.strip();
        if (value.isEmpty() && !label.isEmpty()) items.add(new Item(-1,"",label));
        else if (!value.isEmpty()) items.add(new Item(group,label,value));
    }

    private static List<Item> parse(String notes) {
        List<Item> items=new ArrayList<>();
        for (String part:notes.replace("\r\n","\n").split("\\n\\h*\\n+")) {
            Matcher m=LABEL.matcher(part);
            int start=0, group=-1;
            String label="";
            while(m.find()) {
                add(items,group,label,part.substring(start,m.start()));
                group=m.group(1)!=null ? 0 : m.group(2)!=null ? 1 : 2;
                label=m.group(group+1);
                start=m.end();
            }
            add(items,group,label,part.substring(start));
        }
        return items;
    }

    private static JTextArea text(String value, Font font, Color color, int width) {
        JTextArea a=new JTextArea(value);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        a.setFont(font);
        a.setBorder(null);
        a.setMargin(new Insets(0,0,0,0));
        a.setForeground(color);
        a.setEditable(false);
        a.setOpaque(false);
        a.setCaretPosition(0);
        a.setSize(width,Short.MAX_VALUE);
        a.setPreferredSize(new Dimension(width,a.getPreferredSize().height));
        return a;
    }

    // Return null for ordinary prose. The reader retains its existing presentation for those notes.
    static JPanel create(String notes,int width) {
        List<Item> items=parse(notes);
        if (items.stream().noneMatch(i -> i.group>=0)) return null;
        JPanel stack=new JPanel();
        stack.setLayout(new BoxLayout(stack,BoxLayout.Y_AXIS));
        stack.setOpaque(false);
        stack.setAlignmentX(0);
        float scale=PaperPanel.FONT_SCALE;
        Font body=PaperPanel.NORMAL.deriveFont(Font.PLAIN,(float)Math.round(15*scale));
        Font label=PaperPanel.NORMAL.deriveFont(Font.BOLD,(float)Math.round(14*scale));
        FontMetrics fm=stack.getFontMetrics(label);
        int col=items.stream().mapToInt(i -> fm.stringWidth(i.label)).max().orElse(0)+2;
        int pad=Math.round(11*scale), gap=Math.round(10*scale), inner=width-2*pad-3;
        boolean narrow=inner-col-gap<Math.round(166*scale);
        JPanel group=null;
        int prev=-1;
        for(Item item:items) {
            int idx=item.group;
            if(idx<0 || prev!=idx) {
                if(group!=null)stack.add(Box.createVerticalStrut(7));
                group=new JPanel();
                group.setLayout(new BoxLayout(group,BoxLayout.Y_AXIS));
                group.setBackground(idx<0?Color.WHITE:TINT[idx]);
                group.setAlignmentX(0);
                group.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0,3,0,0,idx<0?PaperPanel.DIM:RULE[idx]),
                    new EmptyBorder(5,pad,5,pad)));
                stack.add(group);
            }
            prev=idx;
            JPanel row=new JPanel(new BorderLayout(gap,2));
            row.setOpaque(false);
            row.setAlignmentX(0);
            row.setBorder(new EmptyBorder(3,0,3,0));
            if(idx>=0) {
                JTextArea name=text(item.label,label,INK[idx],narrow?inner:col);
                name.getAccessibleContext().setAccessibleName(item.label);
                row.add(name,narrow?BorderLayout.NORTH:BorderLayout.WEST);
            }
            JTextArea content=text(item.text,body,PaperPanel.INK,idx<0||narrow?inner:inner-col-gap);
            content.getAccessibleContext().setAccessibleName(idx<0?"结果解读":item.label+"正文");
            row.add(content,BorderLayout.CENTER);
            group.add(row);
        }
        Dimension size=new Dimension(width,stack.getPreferredSize().height);
        stack.setPreferredSize(size);
        stack.setMaximumSize(size);
        stack.setMinimumSize(size);
        return stack;
    }
}
