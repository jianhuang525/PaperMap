# PaperMap

PaperMap 为 Windows 上的 Freeplane 增加本地 PDF 阅读侧栏。选中导图节点即可查看对应段落、整图、子图解读和作者原图注。PDF 标记仅用于显示，不改写原文件。

## 文件与隐私

本仓库维护阅读组件、Windows 启动器、定位生成器和安装脚本。用户导图、论文、提取的文字、定位表与机器配置不属于源码，均不入库。普通 Freeplane 导图也可编辑。只有带匹配定位表的导图才会联动原文。

- [使用说明](src/使用说明.md)
- [依赖和来源](src/组件来源.txt)
- [Windows 构建脚本](src/build.ps1)

## 从源码构建

准备 Windows x64、PowerShell 7、带 Java 21 运行时和编译器的 Freeplane 1.13.5、Apache PDFBox App 3.0.6、.NET Framework 4.x 的 C# 编译器、Python 及 Pillow、NSIS 3。将 makensis.exe 加入 PATH。请在全新工作副本中运行构建，保留已用的上游发行版和相应许可证。

```powershell
./src/build.ps1 -Freeplane "C:\Deps\Freeplane" -PdfBox "C:\Deps\pdfbox-app-3.0.6.jar" -Python "python"
```

打包结果位于 release。定位生成器还需要 pdfplumber。组件只从本地读取导图和 PDF，不依赖外部服务。发布前请单独核对所包含的第三方许可和对应源码。

## 许可证

新增代码按 GPL-2.0-or-later 提供。上游组件保留各自许可。本项目是独立集成版本。

## 切换版本与验证

主分支 main 对应当前版本。release/v1.0.0 和 release/v1.1.0 保留各次发布时的源码。要继续修改旧版，可从对应版本创建新分支，例如在 GitHub 已克隆的仓库里运行以下命令。

```powershell
git switch -c feature/reading-layout origin/release/v1.1.0
```

构建后可用合成的双页 PDF 测试切换、翻页和缩放，不需要研究资料。

```powershell
./tests/check.ps1 -App ./build/app
```

[查看版本差异说明](CHANGELOG.md)
