# 第三方代码声明 / Third-Party Notice

本项目的贴吧接口实现（`app/src/main/java/com/f7goods/agg/TiebaApi.java`）
参考并移植自 TiebaLite：

- 项目：TiebaLite
- 作者：HuanCheng65
- 仓库：https://github.com/HuanCheng65/TiebaLite
- 许可：GNU General Public License v3.0（见 LICENSE-GPL-3.0.txt）

移植内容：请求参数、`sign` 计算方式（排序参数 + "tiebaclient!!!" 后取 MD5）、接口路径。

依据 GPL-3.0，本项目的相应衍生部分同样以 GPL-3.0 分发。