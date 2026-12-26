using System;
using System.Diagnostics;
using System.IO;
using System.Text;
using System.Windows.Forms;
using System.Runtime.InteropServices;
using System.Reflection;
[assembly: AssemblyTitle("PaperMap 论文脑图阅读器")]
[assembly: AssemblyDescription("Freeplane and local PDF reading")]
[assembly: AssemblyProduct("PaperMap")]
[assembly: AssemblyVersion("1.1.0.0")]
internal static class PaperMap {
    [DllImport("user32.dll")] static extern bool SetProcessDPIAware();
    [STAThread] static void Main(string[] args) {
        try {
            SetProcessDPIAware();
            var root = AppDomain.CurrentDomain.BaseDirectory;
            var start = Path.Combine(root, "runtime", "bin", "javaw.exe");
            var folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "PaperMap");
            var settings = Path.Combine(folder, "1.12.x");
            Directory.CreateDirectory(settings);
            var config = Path.Combine(settings, "auto.properties");
            if (!File.Exists(config)){
                var area = Screen.PrimaryScreen.WorkingArea;
                string init = "appwindow_width="+Math.Max(860,area.Width-120)+"\nappwindow_height="+Math.Max(600,area.Height-132)+
                   "\nappwindow_x=50\nappwindow_y=40\nappwindow_state=6\nhugeFontsFixed2=true\nlastMode=MindMap\nuse_split_pane=false\nfold_on_click_inside=false\nmouse_over_selection=disabled\nmouse_over_folding=disabled\noutlineVisible=false\nleftToolbarVisible=false\nstyleScrollPaneVisible=false\n";
                File.WriteAllText(config, init, Encoding.ASCII);
            }
            var command = new StringBuilder("--add-exports=java.desktop/sun.awt.shell=ALL-UNNAMED --add-exports=java.desktop/com.sun.java.swing.plaf.windows=ALL-UNNAMED --add-exports=java.desktop/sun.awt=ALL-UNNAMED --add-exports=java.desktop/sun.swing=ALL-UNNAMED --add-opens=java.desktop/javax.swing.text.html=ALL-UNNAMED -Djava.security.manager=allow -Djbr.java.io.use.nio=false ");
            command.Append("\"-Duser.home="+folder+"\" \"-Dorg.freeplane.userfpdir="+folder+"\" -jar freeplanelauncher.jar");
            foreach (string candidate in args){
                if(!String.Equals(Path.GetExtension(candidate),".mm",StringComparison.OrdinalIgnoreCase) || !File.Exists(candidate))
                    throw new ArgumentException("请选择可读的 .mm 思维导图文件。");
                command.Append(" \""+Path.GetFullPath(candidate)+"\"");
            }
            var info=new ProcessStartInfo(start,command.ToString());
            info.WorkingDirectory=root;info.UseShellExecute=false;
            Process.Start(info);
        } catch(Exception e){
            MessageBox.Show("打开失败。\n"+e.Message,"PaperMap",MessageBoxButtons.OK,MessageBoxIcon.Error);
        }
    }
}
