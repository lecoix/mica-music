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

## 批 2：`audio/` 与 `data/` 枚举与模型（`strings_audio.xml` / `strings_data.xml`）

### 均衡器预设（`strings_audio.xml`）
| Resource Key | 中文（`values-zh`） | English（`values`） |
| --- | --- | --- |
| `eq_preset_normal` | 默认 | Normal |
| `eq_preset_classical` | 古典 | Classical |
| `eq_preset_dance` | 舞曲 | Dance |
| `eq_preset_flat` | 平衡 | Flat |
| `eq_preset_folk` | 民谣 | Folk |
| `eq_preset_heavy_metal` | 重金属 | Heavy Metal |
| `eq_preset_hip_hop` | 嘻哈 | Hip Hop |
| `eq_preset_jazz` | 爵士 | Jazz |
| `eq_preset_pop` | 流行 | Pop |
| `eq_preset_rock` | 摇滚 | Rock |

### 主题色、图标与云母背景预设
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `accent_color_purple` | 云母紫 | Violet | 主题色 / 启动图标 |
| `accent_color_gold` | 鎏金 | Gold | 主题色 |
| `accent_color_teal` | 天青 | Celadon | 主题色 / 启动图标 |
| `accent_color_coral` | 珊瑚 | Coral | 主题色 / 启动图标 |
| `accent_color_dynamic` | 动态取色 | Dynamic Color | Material You 取色 |
| `launcher_icon_dawn` | 晨曦 | Dawn | 启动图标 / 云母背景 |
| `launcher_icon_cream` | 素笺 | Cream Ink | 启动图标 |
| `launcher_icon_midnight` | 夜紫 | Midnight Purple | 启动图标 |
| `launcher_icon_gold` | 暗金 | Gilded Night | 启动图标 |
| `mica_preset_dusk` | 薄暮 | Dusk | 云母背景预设 |
| `mica_preset_midnight` | 午夜 | Midnight | 云母背景预设 |
| `mica_preset_aurora` | 极光 | Aurora | 云母背景预设 |
| `mica_preset_fog` | 轻雾 | Mist | 云母背景预设 |

### 播放器封面、背景、迷你栏与布局
| Resource Key | 中文（`values-zh`） | English（`values`） |
| --- | --- | --- |
| `mini_player_style_floating_island` | 浮岛卡片 | Floating Card |
| `mini_player_style_audiophile` | 极简 Hi-Fi | Minimal Hi-Fi |
| `player_cover_mode_custom_standard` | 自定义标准 | Custom Standard |
| `player_cover_mode_particle` | 粒子封面 | Particle Cover |
| `player_cover_mode_pause_fold` | 平行封面带 | Parallel Strip |
| `player_cover_mode_retro_3d` | 复古立体封面 | Retro 3D Cover |
| `player_cover_mode_photo_stack` | 拍立得回忆 | Polaroid Memories |
| `player_bg_artwork_gradient` | 封面渐变 | Cover Gradient |
| `player_bg_cover_glow` | 封面模糊 | Cover Blur |
| `player_bg_dynamic_light` | 动态烟云 | Dynamic Mist |
| `player_bg_dynamic_artwork` | 流光溢彩 | Flowing Light |
| `player_bg_star_map` | 星图 | Star Map |
| `player_bg_rain_glass` | 雨幕玻璃 | Rain Glass |
| `cover_display_crop_fill` | 裁剪铺满 | Crop to Fill |
| `cover_display_fit_original` | 保留原比例 | Original Aspect |
| `hires_badge_gold_label` | 黄底镂空 | Gold Cutout |
| `status_bar_player_only` | 仅播放页隐藏 | Hide in Player Only |
| `status_bar_non_player_only` | 仅非播放页隐藏 | Hide Outside Player |
| `status_bar_all` | 全部隐藏 | Hide Everywhere |

### 歌词样式、逐字动效与外部歌词
| Resource Key | 中文（`values-zh`） | English（`values`） |
| --- | --- | --- |
| `lyrics_theme_list` | 经典列表 | Classic List |
| `lyrics_theme_cloud` | 歌词云 | Lyric Cloud |
| `lyrics_theme_letter` | 信笺 | Letter |
| `lyrics_word_anim_hard_fill` | 硬边逐字填充 | Crisp Fill |
| `lyrics_word_anim_syllable_lift` | 音节抬升 | Syllable Lift |
| `lyrics_word_anim_soft_fill` | 柔边逐字填充 | Soft Fill |
| `lyrics_word_anim_word_step` | 纯逐字切换 | Word Step |
| `lyrics_bilingual_all` | 全部显示 | All Lyrics |
| `lyrics_bilingual_original` | 仅原文 | Original Only |
| `lyrics_bilingual_translation` | 仅翻译 | Translation Only |
| `external_lyrics_mode_desktop` | 桌面歌词 | Floating Lyrics |
| `external_lyrics_mode_status_bar` | 状态栏歌词 | Status Bar Lyrics |
| `external_lyrics_visibility_hide_in_app` | 在软件内隐藏 | Hide in App |
| `external_lyrics_color_single` | 单色 | Solid Color |
| `external_lyrics_color_gradient` | 多色混合 | Multi-Color Blend |

### 排序、浏览、音调与歌曲详情
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `folder_browse_hierarchy` | 层级浏览 | Hierarchical | 文件夹浏览模式 |
| `folder_browse_music_folders` | 扁平浏览 | Flat Folders | 文件夹浏览模式 |
| `player_info_pitch_positive` / `negative` / `zero` | `+%1$d 半音` / `%1$d 半音` / `0 半音` | `+%1$d st` / `%1$d st` / `0 st` | 变调缩写 |
| `song_detail_integrated_loudness` | 综合响度 | Integrated Loudness | EBU R128 / LUFS |
| `song_detail_sample_peak` | 采样峰值 | Sample Peak | 音频峰值 |
| `song_detail_normalization_gain` | 标准化增益 | Normalization Gain | 响度标准化 |
| `song_detail_loudness_mica` | `%1$.1f LUFS · Mica 分析` | `%1$.1f LUFS · Mica Analysis` | 本地扫描响度来源 |
| `song_detail_listen_minutes` | `%1$d 分钟` | `%1$d min` | `plurals` |
| `media_source_remote` | 远程曲库 | Remote Library | |
| `media_source_mediastore` | MediaStore 媒体库 | MediaStore Library | |
| `media_source_folder_saf` | 文件夹（SAF） | Folder (SAF) | |
| `media_source_folder_scan` | 文件夹扫描 | Folder Scan | |

