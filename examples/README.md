# 生计方式与肠道菌群 · PaperMap 示例

**问题**　群体的平均菌群特征，能代表每一个人吗？

用一篇真实的开放获取论文练习核对证据。中文导图有 30 个节点，覆盖正文 Fig. 1–7 的 13 个图面。每个图面都有原图、中文解读、原始图注和对应的正文段落。示例只涵盖主文，未收录补充图表。

## 第一次打开

1. 安装 [PaperMap Windows x64](https://github.com/jianhuang525/PaperMap/releases/latest)，将 [示例 ZIP](https://github.com/jianhuang525/PaperMap/raw/refs/heads/main/examples/PaperMap-example.zip) 完整解压到可写的本机文件夹。
2. 双击 `Start.cmd`。首次使用时，脚本从 PubMed Central 下载 9 页 PDF（820,383 字节），核对 SHA256，生成只适用于当前文件夹的定位表，再用 PaperMap 打开 `Microbiome.mm`。无需管理员权限，无需另装 Python。
3. 按 **Alt+2** 切换双栏。点「摘要」看原文高亮。点圆圈展开分支，点文字切换右栏内容。以后可离线双击 `Microbiome.mm`，移动整个文件夹后再运行一次 `Start.cmd`。

## 试着读一张图

| 操作 | 看哪里 | 想一想 |
| --- | --- | --- |
| 搜索 `Fig. 3a` | 点的颜色对应生计方式，形状对应研究来源 | 人群分开时，研究来源是否也不同？ |
| 点「下一图」到 `Fig. 3b` | 三张饼图分别汇总三个人群 | Matses 的约 58% 是模型给狩猎采集参照的组内平均权重。 |
| 再到 `Fig. 3c` | 整张组图下方的橙框中，一人一根柱 | 同一个群体里，哪些人的颜色构成与多数人不同？ |
| 点「对应正文」，再点「原页」 | 从第 5 页的图回到第 3 页的结果段落 | 作者写的约 64%–85% 指符合本组特征的个体比例。这个分母和饼图的平均权重不同。 |

按 **Alt+Q** 可以直接搜索图号。点「定位」可从 PDF 整页回到节点。再读 Fig. 6a、6b 和 7，比较亲缘关系与预测功能各能支持什么结论。

## 文件与排错

- `Microbiome.mm` 是可编辑的脑图，使用其他 Freeplane 兼容软件也可浏览结构。`图版/Microbiome.阅读定位.tsv.in` 是公开模板。脚本只从模板生成同目录的 `.tsv`，不改动 PDF、导图、系统设置或软件。
- 如果网络受限，可从 [PMC 下载指定 PDF](https://pmc-oa-opendata.s3.amazonaws.com/PMC4386023.2/PMC4386023.2.pdf)，原样保存为与导图同目录的 `PMC4386023.2.pdf`，再运行 `Start.cmd`。其他版本可能页数或版式不同。脚本遇到已有 PDF 的校验值不符会停止。
- 若希望自己打开软件，可在示例目录的命令提示符运行 `Start.cmd --prepare`，然后在 PaperMap 的「文件 → 打开」中选择 `Microbiome.mm`。
- 不运行脚本也可手动配置。将模板复制为 `图版/Microbiome.阅读定位.tsv`，仅把第 2 行末尾的 `@PDF@` 替换为该 PDF 的完整本地路径，不加引号。保留制表符，使用 UTF-8 保存，再重新打开导图。
- 分享时请使用原始示例 ZIP。生成的 `.tsv` 含本机文件路径，请勿上传。移动文件夹前如已自定义定位表，请先备份。脚本检测到手工修改的注释会停止。

## 论文来源

Obregon-Tito AJ et al. [Subsistence strategies in traditional societies distinguish gut microbiomes](https://doi.org/10.1038/ncomms7505). *Nature Communications* **6**, 6505 (2015). [PMC4386023](https://pmc.ncbi.nlm.nih.gov/articles/PMC4386023/) · [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)

中文导读与证据评价由 PaperMap 示例编写，原文以作者发表版本为准。原始 PDF 由 PMC 提供，未打包进示例。高亮和子图框只在阅读器中显示。

指定 PDF 的 SHA256 为 `cecd972b4accb90a8c0a209e9db1b00023632c7fc49da8efe3704895f51e2eb9`。
