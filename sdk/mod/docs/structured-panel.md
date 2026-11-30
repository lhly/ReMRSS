# 为 Mod 声明使用面板

把要查看的结果、现在就执行的动作、以后也生效的偏好分开写。支持结构化面板的映桥会按内容生成页面，不需要为每个 Mod 写一套布局。没有声明内容的区块不会出现，也不需要给 Mod 选一个分类来决定控件。

在 Mod 源码根目录新建 `panel.v1.json`。例如，一个阅读打卡 Mod 可以直接在详情记录进度，另开「设置」修改目标：

```json
{
  "version": 1,
  "summary": "记录阅读进度，并设置目标页数。",
  "status": [
    {"type": "settings.row", "label": "已读页数", "value": {"bind": "state.pages"}}
  ],
  "actions": [
    {"type": "ui.button", "label": "记一页", "onPress": {"type": "event", "name": "reading.mark"}}
  ],
  "settings": [
    {"type": "settings.number", "label": "阅读目标页数", "value": {"bind": "config.goal"}, "min": 1, "max": 999}
  ]
}
```

| 字段 | 何时使用 |
| --- | --- |
| `summary` | 简要告诉用户这个 Mod 能做什么。必填，1–160 个 UTF-16 代码单元。 |
| `status` | 最多 6 个 `settings.row`，每行必须有 `value` 绑定，可附 `hint`，不可点击。 |
| `actions` | 最多 3 个 `ui.button` 或 `ui.confirm`。会丢失数据的动作应使用 `ui.confirm`。如果没有宿主启动操作，第一个普通按钮为主操作；作者不能指定样式。 |
| `settings` | 最多 12 个 `settings.input`、`settings.number`、`settings.toggle`、`settings.select` 或 `settings.action`。每项绑定不同的 `config.*` 字段；宿主提供保存和取消。没有字段就不显示「设置」。 |
| `tool` | 复杂交互确实需要完整原生场景时，填工具名（如「编辑规则」）。宿主把 `settings.ui.json` 放在单独的次级入口，而不是把它展开到详情。 |

每个列表内的标签必须唯一；标签、工具名最长 80 个 UTF-16 代码单元。文件最大 24 KiB。结构化面板不接受自定义布局、样式或显隐条件；沿用[原生 UI 的节点、数据绑定和授权规则](mod-sdk.md)。要显示「显示到背屏」与「预览背屏效果」，Mod 必须声明 `rear.scene`，仅有 `rear.ui.json` 不会产生这两个入口。预览不会运行 Mod 的业务脚本。

## 检查并兼容旧宿主

用 `remrss check <目录>` 检查；`remrss pack` 自动把 `panel.v1.json` 纳入签名载荷，不需要修改 manifest 格式版本。保留 v1 manifest 中的两个场景：`settings.ui.json` 是旧宿主的完整交互入口，声明 `tool` 时也是新宿主的工具场景；没有背屏能力时保留一个合法的 `rear.ui.json` 即可。没有声明面板的旧 Mod 会继续通过「打开模块面板」进入原场景。

可运行的[阅读打卡示例](../examples/reading-log/)提供完整的 manifest、草稿保存、事件和旧场景。从 SDK 根目录运行：

```sh
./bin/remrss check examples/reading-log
./bin/remrss test examples/reading-log
./bin/remrss pack examples/reading-log --key author-private.pem --out reading-log.zip
./bin/remrss check reading-log.zip
```
