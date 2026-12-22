# Mica English i18n Glossary

本术语表随 `feat/english-i18n` 各批次滚动维护，用于统一英文界面、通知、小组件与设置项的措辞风格。

## 基本原则
- **默认资源**：`res/values/` 存放英文兜底，`res/values-zh/` 存放简体中文；按模块拆分为 `strings_*.xml`。
- **语言策略**：跟随系统语言 + Android 13+ 系统应用语言（`localeConfig`），不提供应用内语言切换。
- **落库兼容**：数据库与扫描器继续持久化中文哨兵字符串（`未知艺人` / `未知艺术家` / `未知专辑` / `未知标题`），仅在展示层通过 `MetadataSentinels` 映射。
- **命名风格**：简洁自然的英文音乐播放器习惯用语（如 `Unknown Artist`、`Large Cover`），按钮/操作采用首字母大写的短动词。

## 批 1：底座与通用词条（`strings.xml` / `strings_common.xml`）

### 品牌、模块与小组件
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `app_name` | Mica | Mica | `translatable="false"` |
| `lyricon_module_description` | 咕咕咕 | Mica Lyricon provider | Lyricon 模块描述 |
| `widget_playback_name` | 自适应 | Adaptive | 自适应播放小组件 |
| `widget_tap_to_open` | 轻触打开 Mica | Tap to open Mica | 小组件空态提示 |
| `widget_artwork_name` | 大封面 | Large Cover | 大封面小组件 |
| `widget_minimal_square_name` | 四宫格 | 2×2 Grid | 四宫格小组件 |

### 元数据兜底哨兵（展示层映射）
| Resource Key | 中文（`values-zh`） | English（`values`） | 落库哨兵值 |
| --- | --- | --- | --- |
| `unknown_artist` | 未知艺人 | Unknown Artist | `未知艺人`、`未知艺术家`、`<unknown>`、空串 |
| `unknown_album` | 未知专辑 | Unknown Album | `未知专辑`、`<unknown>`、空串 |
| `unknown_title` | 未知标题 | Unknown Title | `未知标题`、`<unknown>`、空串 |

### 通用操作动词
| Resource Key | 中文（`values-zh`） | English（`values`） |
| --- | --- | --- |
| `action_cancel` | 取消 | Cancel |
| `action_confirm` | 确定 | Confirm |
| `action_save` | 保存 | Save |
| `action_delete` | 删除 | Delete |
| `action_close` | 关闭 | Close |
| `action_retry` | 重试 | Retry |
| `action_reset` | 重置 | Reset |
| `action_done` | 完成 | Done |
| `action_edit` | 编辑 | Edit |
| `action_search` | 搜索 | Search |
| `action_back` | 返回 | Back |
| `action_more` | 更多 | More |
