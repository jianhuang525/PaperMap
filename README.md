# PaperMap

PaperMap 为 Windows 上的 Freeplane 增加本地 PDF 阅读侧栏。选中导图节点即可查看对应段落、整图、子图解读和作者原图注。PDF 标记仅用于显示，不改写原文件。

## 界面预览

在左侧选择 **Fig. 3c**，右侧会显示原论文中的整张组图。橙框标出子图 c，可以直接和上方的群体平均值对照。

[![双栏视图中选中 Fig. 3c，右侧同时显示散点图、群体饼图和橙框内的个体堆叠柱图](docs/screenshots/figure.png)](docs/screenshots/figure.png)

| 导图总览 · Alt+1 | 摘要高亮 · Alt+2 | 结果解读 · Alt+3 |
| :---: | :---: | :---: |
| [![展开四项结果，逐一查看对应图号](docs/screenshots/paper-map.png)](docs/screenshots/paper-map.png) | [![选中摘要，右栏高亮目标原句并显示中文说明](docs/screenshots/abstract.png)](docs/screenshots/abstract.png) | [![阅读模式下查看图中发现、证据边界和读图说明](docs/screenshots/interpretation.png)](docs/screenshots/interpretation.png) |

点击图片可放大。截图中的摘要与 Fig. 3 来自 [Obregon-Tito 等，Nature Communications (2015)](https://doi.org/10.1038/ncomms7505)，按 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) 使用。橙框、黄色高亮和中文导读由 PaperMap 展示。

## 用一篇论文试读

**[下载示例 ZIP](https://github.com/jianhuang525/PaperMap/raw/refs/heads/main/examples/PaperMap-example.zip)** · [分步说明与手动配置](examples/README.md) · [原论文](https://doi.org/10.1038/ncomms7505)

同一个群体里，每个人的肠道菌群都像群体平均值吗？用这篇 *Nature Communications* 论文练习从结论回到原图和原句。示例包含 30 个中文节点，覆盖主文 7 张图的 13 个图面。

1. 安装 [PaperMap](https://github.com/jianhuang525/PaperMap/releases/latest)，完整解压示例，双击 `Start.cmd`。首次运行会从 PubMed Central 下载并校验原文，之后可离线使用。
2. 按 **Alt+2** 切到双栏，点「摘要」看原句高亮。按 **Alt+Q** 搜索 `Fig. 3b`，回车后点「下一图」，比较饼图中的群体均值与 `Fig. 3c` 中的单人柱形。
3. 点「结果解读」「原图注」「对应正文」，核对这两幅图各自能回答什么问题。移动文件夹后重新运行 `Start.cmd` 即可更新本机路径。

## 下载和回退

[下载最新版 Windows x64 安装包](https://github.com/jianhuang525/PaperMap/releases/latest) · [所有版本](https://github.com/jianhuang525/PaperMap/releases) · [1.1.0 安装程序](https://github.com/jianhuang525/PaperMap/releases/download/v1.1.0/PaperMap-1.1.0-win64-Setup.exe)

在 Release 页的 Assets 中下载同一版本的 `.exe` 和 `.exe.sha256`。安装程序内含 Java 运行环境。1.1.0 未作代码签名。在下载目录打开 PowerShell，核对以下两行输出的哈希值，一致后再安装。

```powershell
Get-FileHash .\PaperMap-1.1.0-win64-Setup.exe -Algorithm SHA256
Get-Content .\PaperMap-1.1.0-win64-Setup.exe.sha256
```

从 1.1.0 起保留各版安装包。回退前请保存并备份导图、图版、定位表和 PDF，退出 PaperMap 后卸载当前程序，再安装目标版。换电脑时，请另行迁移资料并检查 PDF 路径。每版的 Source code 压缩包可用于修改对应版本。

## 文件与隐私

本仓库维护阅读组件、Windows 启动器、定位生成器和安装脚本。用户导图、论文、提取的文字、定位表与机器配置不属于源码，均不入库。普通 Freeplane 导图也可编辑。只有带匹配定位表的导图才会联动原文。

- [使用说明](src/使用说明.md)
- [依赖和来源](src/组件来源.txt)
- [Windows 构建脚本](src/build.ps1)

## 从源码构建

准备 Windows x64、PowerShell 7、带 Java 21 运行时和编译器的 Freeplane 1.13.5、Apache PDFBox App 3.0.6、.NET Framework 4.x 的 C# 编译器、Python 及 Pillow、NSIS 3。将 makensis.exe 加入 PATH。请在全新工作副本中运行构建，保留已用的上游发行版和相应许可证。

```powershell
./src/build.ps1 -Freeplane "./Deps/Freeplane" -PdfBox "./Deps/pdfbox-app-3.0.6.jar" -Python "python"
```

构建只接受与 [Freeplane 文件清单](src/freeplane-1.13.5.sha256) 一致的 1.13.5 Windows 发行文件，保留其中的原版帮助导图。新增依赖、插件或帮助文件时，先核对上游来源和差异。阅读器缺少核心类或夹带未登记文件时打包会停止。请使用独立的空构建目录，避免覆盖已发布的安装包。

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

上面的测试检查阅读切换、导图索引和插件生命周期。生成器和安装清单另有离线测试，使用带 Pillow、pdfplumber、ReportLab、pypdf、pypdfium2 的 Python 环境。

```powershell
python -B -m unittest discover -s tests -p "test_*.py"
```

[查看版本差异说明](CHANGELOG.md)

## 发布新版本

每次正式更新都发布同一版本的源码、Windows x64 安装程序和 SHA256。保留已有版本分支、标签和附件。以下命令在仓库根目录用 PowerShell 7 运行。

1. 从 GitHub 的 `main` 开始，更新版本号、组件清单和 `CHANGELOG.md` 中的 `## X.Y.Z` 小节。核对变更和许可，只提交审核过的代码和文档。将提交同步到 `main`，在该提交的干净副本中按上文构建、测试，检查安装包内容及安装效果。
2. 生成或检查校验文件。默认只做本地检查，已有同名校验文件不一致时会停止。

```powershell
$version = ((Select-String -Path ./src/MANIFEST.MF -Pattern '^Bundle-Version: (.+)$').Matches[0].Groups[1].Value).Trim()
./src/release.ps1 -Version $version -Mode Prepare
```

3. 发布新版本。若当前会话已有本仓库可写的 `GH_TOKEN`，可使用以下命令。脚本核对本地提交与 GitHub `main` 的文件树，检查版本递增，建立或核对 `release/vX.Y.Z` 分支，在草稿中核验两个附件的名称、大小和 SHA256，随后发布同一提交的 `vX.Y.Z` 并核对 Latest。脚本不保存凭据，不强推，也不替换旧附件。

```powershell
./src/release.ps1 -Version $version -Mode Publish
```

也可直接用 GitHub 网页发布。先从已核对的提交创建版本分支，再在 [Releases](https://github.com/jianhuang525/PaperMap/releases) 中以该分支为目标创建同名版本标签 `vX.Y.Z`。填写本版更新说明，把两个文件添加到 Assets。若上传中断，先检查原草稿，仅补齐缺失附件。确认内容后发布正式版。

4. 用以下命令独立复核公开版本。它无需登录，优先使用本地对应版本标签，没有该标签时使用当前提交。核验历史版本时，请将 `$version` 设为目标版本并备好同版安装包与校验文件。

```powershell
./src/release.ps1 -Version $version -Mode Verify
```
