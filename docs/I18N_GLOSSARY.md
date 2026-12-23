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

## 批 3：`playback/`、`media/`、`actions/`、`util/`、`widget/` 与根包（`strings_playback.xml`）

### 小组件、外部打开与歌曲操作
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `widget_no_playback_history` | 暂无播放记录 | No playback history | 同时修复 `MicaPlaybackWidget.kt` 原有 UTF-8 乱码 |
| `external_audio_unreadable` | 无法读取所选音乐文件 | Unable to read the selected audio file | 外部音频打开失败提示 |
| `song_action_share_chooser` | 分享歌曲 | Share Song | 系统分享选择器标题 |
| `song_action_edit_tags_chooser` | 编辑音乐标签 | Edit Music Tags | 外部标签编辑器选择器标题 |
| `song_delete_file_and_lib` | 已从设备删除 | Deleted from device | 删除文件并移除曲库 |
| `song_delete_lib_only` | 已从曲库移除（无法删除文件） | Removed from library (unable to delete file) | 仅从曲库移除 |

### 外部歌词会话按钮与睡眠定时
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `external_lyrics_action_show` / `hide` | 开启桌面歌词 / 关闭桌面歌词 | Show Floating Lyrics / Hide Floating Lyrics | MediaSession 自定义按钮 |
| `external_lyrics_action_lock` / `unlock` | 锁定桌面歌词 / 解锁桌面歌词 | Lock Floating Lyrics / Unlock Floating Lyrics | MediaSession 自定义按钮 |
| `sleep_timer_menu_title` | 睡眠定时 | Sleep Timer | 菜单标题 |
| `sleep_timer_menu_track_end` | 睡眠定时 · 当前曲结束后停止 | Sleep Timer · Stop after current track | 单曲结束后停止 |
| `sleep_timer_menu_remaining` | 睡眠定时 · 剩余 %1$s | Sleep Timer · %1$s left | 倒计时进行中 |
| `sleep_timer_minutes` | `%1$d 分钟` | `%1$d min` | `plurals` |

### 播放报错、运行态提示与 USB / 响度
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `playback_error_dff_unsupported` | 暂不支持 DFF/DSDIFF，请使用 DSF | DFF/DSDIFF is not supported. Please use DSF instead. | DSD 路由提示 |
| `playback_error_with_song` | `「%1$s」%2$s` | `“%1$s”: %2$s` | 带曲目标题的报错前缀 |
| `playback_msg_added_play_next` | 已加入下一首播放 | Added to Play Next | 队列操作提示 |
| `playback_msg_already_playing` | 正在播放该歌曲 | Already playing this track | 重复点播提示 |
| `playback_msg_mv_fallback` | MV 无法播放，已继续播放音乐 | Music video unavailable; continuing audio playback | MV 降级提示 |
| `usb_output_shared_restored` | 已恢复 Android 共享输出 | Android shared output restored | USB 独占退出恢复 |
| `loudness_error_dsf_only` | 响度扫描仅支持 DSF，不支持 DFF/DSDIFF | Loudness analysis supports DSF only; DFF/DSDIFF is not supported | 响度分析格式限制 |

### 播放能力诊断与崩溃日志导出
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `diag_label_playback_backend` | 播放后端 | Playback Backend | 诊断标签 |
| `diag_value_playback_backend` | Media3 单链路（ExoPlayer） | Media3 Single Pipeline (ExoPlayer) | 诊断值 |
| `diag_value_dsf_route` | Media3（DsfExtractor + Exo FFmpeg + DSD 降采样） | Media3 (DsfExtractor + Exo FFmpeg + DSD Downsampling) | DSF 播放链路 |
| `diag_crash_log_subject` | Mica Music 闪退日志 | Mica Music Crash Log | 分享主题 |
| `diag_crash_log_chooser` | 导出闪退日志 | Export Crash Log | 分享选择器标题 |

## 批 4：`ui/components/` 与 `ui/overlay/`（`strings_components.xml`）

### 侧边抽屉导航
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `drawer_section_library` | 曲库 | Library | 抽屉分组标题 |
| `drawer_section_discover` | 发现 | Discover | 抽屉分组标题 |
| `drawer_section_playlists` | 歌单 | Playlists | 抽屉分组标题 |
| `drawer_item_songs` | 歌曲 | Tracks | 导航项（与 `Track` 术语一致） |
| `drawer_item_artists` | 艺术家 | Artists | 导航项 |
| `drawer_item_albums` | 专辑 | Albums | 导航项 |
| `drawer_item_folders` | 文件夹 | Folders | 导航项 |
| `drawer_item_remote` | 远程曲库 | Remote | 导航项 |
| `drawer_item_recent` | 最近播放 | Recently Played | 导航项 |
| `drawer_item_library_analysis` | 音乐库分析 | Library Insights | 导航项 |
| `drawer_item_new_playlist` | 新建歌单 | New Playlist | 操作项 |
| `drawer_item_equalizer` | 均衡器 | Equalizer | 底部导航项 |
| `drawer_item_about` | 关于 | About | 底部导航项 |
| `drawer_item_settings` | 设置 | Settings | 底部导航项 |

### 排序、显示设置与列表信息栏
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `sort_and_display_title` | 排序与显示 | Sort & Display | 排序面板标题 |
| `sort_by_label` | 排序依据 | Sort By | 排序字段分组 |
| `sort_order_label` | 方向 | Order | 升降序分组 |
| `info_row_content_label` | 信息行内容 | Info Bar | 曲目副行/信息栏设置 |
| `album_subtitle_label` | 专辑副行 | Album Subtitle | 专辑卡片副行显示 |
| `song_subtitle_label` | 歌曲副行 | Track Subtitle | 歌曲列表副行显示 |
| `trailing_info_label` | 右侧信息 | Right-Side Info | 列表项右侧信息 |
| `action_multi_select` | 多选 | Multi-Select | 批量选择入口 |
| `sort_field_locked` | `%1$s · 已锁定` | `%1$s · Locked` | 固定排序字段提示 |

### 播放队列、调速/音高、歌词偏移与睡眠定时
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `queue_title` | 播放列表 | Up Next | 底部队列 Sheet 标题 |
| `queue_pane_title` | 播放队列 | Playback Queue | 宽屏侧边栏队列标题 |
| `queue_mode_sequential` / `repeat_all` / `repeat_one` / `shuffle` | 顺序播放 / 列表循环 / 单曲循环 / 随机播放 | Sequential / Repeat All / Repeat One / Shuffle | 四态循环模式 |
| `tuning_title` | 速度 / 音高 | Speed / Pitch | 播放微调面板标题 |
| `lyrics_offset_song_title` | 单曲歌词偏移 | Track Lyrics Offset | 单曲偏移面板 |
| `lyrics_offset_global_title` | 全局歌词偏移 | Global Lyrics Offset | 全局偏移面板 |
| `sleep_timer_extend_title` | 自动延长到当前曲结束 | Finish current track | 睡眠定时选项 |
| `sleep_timer_update_action` | 更新定时 | Update Timer | 更新已有定时 |
| `sleep_timer_turn_off_action` | 关闭定时 | Turn Off Timer | 关闭当前定时 |

### 歌曲菜单、歌单选择、空状态、Snackbar 与桌面歌词
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `song_menu_add_to_playlist` | 添加到歌单 | Add to Playlist | 歌曲长按菜单 |
| `song_menu_play_next` | 下一首播放 | Play Next | 歌曲长按菜单 |
| `song_menu_lyrics_offset` | 歌词偏移 | Lyrics Offset | 歌曲长按菜单 |
| `song_menu_share` | 分享 | Share | 歌曲长按菜单 |
| `song_menu_edit_tags_lyrico` | 使用 Lyrico 编辑音乐标签 | Edit Tags with Lyrico | 外部标签编辑入口 |
| `song_menu_track_info` | 歌曲信息 | Track Info | 歌曲详情入口 |
| `song_menu_remove_from_playlist` | 从此歌单中移除 | Remove from Playlist | 歌单内移除 |
| `song_menu_delete_track` | 删除音乐 | Delete Track | 删除曲目 |
| `playlist_create_and_add` | 创建并添加 | Create & Add | 新建歌单并加入 |
| `empty_no_music_title` | 还没有导入音乐 | No Music Imported Yet | 空曲库主标题 |
| `empty_select_music_folder` | 选择曲库文件夹 | Select Music Folder | 空曲库主按钮 |
| `empty_scan_system_library` | 扫描系统音乐库 | Scan System Library | 空曲库次按钮 |
| `empty_permission_title` | 需要读取音频权限 | Audio Permission Required | 权限空状态 |
| `snackbar_title_scan_complete` | 曲库扫描完成 | Library Scan Complete | Snackbar 标题 |
| `snackbar_title_sleep_active` / `ended` / `off` | 睡眠定时已生效 / 已结束 / 已关闭 | Sleep Timer Active / Ended / Off | 睡眠定时反馈 |
| `snackbar_title_error` | 操作未完成 | Action Incomplete | 错误类 Snackbar 标题 |
| `cd_lyrics_interlude` | 间奏 | Interlude | 桌面歌词间奏无障碍标签 |

## 批 5：`ui/screens/home/` 与浏览/歌单/SMB 浏览器（`strings_home.xml`）

### 曲库浏览、空状态与计数复数
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `home_loading_cached_library` | 正在加载本地曲库… | Loading local library… | 启动缓存加载提示 |
| `home_scan_library_first` | 请先扫描曲库 | Please scan your library first | 未扫描引导提示 |
| `home_action_play_all` | 播放全部 | Play All | 专辑/艺术家/文件夹主按钮 |
| `home_action_add_to_playlist` | 加入歌单 | Add to Playlist | 批量/二级页操作 |
| `home_action_add_to_queue` | 加入队列 | Add to Queue | 批量/二级页操作 |
| `track_count_full` | `%1$d 首歌曲` | `%1$d track` / `%1$d tracks` | 完整曲目复数计数 |
| `artist_count` | `%1$d 位艺术家` | `%1$d artist` / `%1$d artists` | 艺术家复数计数 |
| `album_count` | `%1$d 张专辑` | `%1$d album` / `%1$d albums` | 专辑复数计数 |
| `folder_count` | `%1$d 个文件夹` | `%1$d folder` / `%1$d folders` | 文件夹复数计数 |

### 状态栏、顶栏导航与多选操作
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `stats_no_remote_songs` | 暂无远程歌曲 | No remote tracks | 远程页统计空态 |
| `stats_sorted_by_recent` | 按最近播放 | Recently played | 最近播放页排序说明 |
| `stats_no_library_data` | 暂无曲库数据 | No library data | 曲库分析空态 |
| `stats_playlist_empty` | 歌单为空 | Playlist is empty | 歌单统计空态 |
| `stats_scanning` | 扫描中 | Scanning | 扫描状态标签 |
| `stats_not_scanned` | 未扫描 | Not scanned | 未扫描状态标签 |
| `stats_scanned_just_now` | 刚刚扫描 | Just scanned | 刚完成扫描时间标签 |
| `multi_select_all` / `invert` / `clear` | 全选 / 反选 / 清空 | All / Invert / Clear | 多选栏三项操作 |
| `top_bar_folder_depth` | `第 %1$d 层文件夹` | `Level %1$d Folder` | 文件夹浏览层级副标题 |
| `home_search_placeholder` | 搜索歌曲、艺术家、专辑 | Search tracks, artists, albums | 主页搜索框占位提示 |

### 歌单总览、封面与编辑反馈
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `playlist_overview_empty` | 还没有歌单 | No playlists yet | 歌单总览空状态 |
| `playlist_action_import` / `open` / `rename` / `export` / `delete` | 导入歌单 / 打开歌单 / 重命名 / 导出歌单 / 删除歌单 | Import Playlist / Open Playlist / Rename / Export Playlist / Delete Playlist | 歌单操作菜单 |
| `playlist_action_choose_song_cover` | 选择歌曲封面 | Choose Track Cover | 从歌单歌曲选取封面 |
| `playlist_action_import_cover` | 导入封面 | Import Cover | 从相册导入封面 |
| `playlist_cover_use_default` | 使用默认封面 | Use Default Cover | 恢复默认封面 |
| `playlist_import_success` | `已导入 %1$s：%2$d 首歌曲，跳过 %3$d 首` | `Imported %1$s: %2$d tracks added, %3$d skipped` | 歌单导入结果反馈 |
| `home_removed_from_playlist` | 已从歌单移除 | Removed from playlist | 移出歌单 Snackbar |
| `home_tag_editor_not_found` | 未找到可用的标签编辑应用 | No tag editor app found | 外部标签编辑器缺失提示 |

### 远程曲库与 SMB 目录浏览器
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `remote_empty_title` | 暂无已同步的远程歌曲 | No synced remote tracks | 远程曲库空状态 |
| `remote_sync_in_progress` | 正在同步… | Syncing… | 远程同步状态 |
| `action_stop` | 停止 | Stop | 停止同步按钮 |
| `smb_browse_folders_action` | 浏览 SMB 文件夹 | Browse SMB Folders | 进入 SMB 目录浏览 |
| `smb_refresh_folder_action` | 刷新本目录 | Refresh Folder | 刷新当前 SMB 目录 |
| `smb_back_to_remote` | 返回远程歌曲 | Back to Remote | 返回远程歌曲列表 |
| `smb_back_up` | 返回上级 | Up One Level | 返回上一级目录 |
| `smb_connections_title` | SMB 连接 | SMB Connections | SMB 连接列表标题 |
| `smb_action_play_folder` | 播放本目录 | Play Folder | 播放当前 SMB 目录 |
| `smb_action_select_all_level` | 全选本层 | Select All Here | 选中当前层全部曲目 |
| `smb_action_add_to_library` | 加入曲库 | Add to Library | 将 SMB 目录加入曲库 |
| `smb_indexed_with_subdirs` | 已建库 · 包含子目录 | Indexed · Includes subfolders | SMB 建库状态（含子目录） |
| `smb_indexed_current_only` | 已建库 · 仅本层 | Indexed · Current folder only | SMB 建库状态（仅本层） |
| `smb_action_refresh_library` | 刷新曲库 | Refresh Library | 刷新已建库 SMB 目录 |
| `smb_action_remove_from_library` | 移出曲库 | Remove from Library | 从曲库移除 SMB 目录 |
| `smb_include_subfolders` | 包含子目录 | Include subfolders | 加入曲库弹窗勾选项 |

## 批 6：`ui/screens/` 播放/歌词/EQ/音效/关于/教程/详情（`strings_screens.xml`）

### 播放页、歌词与自定义底部面板
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `lyrics_empty` | 暂无歌词 | No lyrics | 紧凑/横屏/展开歌词空态 |
| `letter_lyrics_view_overview` / `back_to_current` | 查看信纸总览 / 回到当前信纸 | View letter overview / Return to current sheet | 信纸歌词视图切换 |
| `letter_lyrics_sheet_number` | `第 %1$d 页` | `Sheet %1$d` | 信纸页码标签 |
| `cd_enter_cover_flow_immersive` | 进入 Cover Flow 沉浸模式 | Enter Cover Flow immersive mode | 横屏封面流入口无障碍标签 |
| `sleep_timer_set_toast` | `%1$s后将停止播放` | `Will stop playback after %1$s` | 睡眠定时生效提示（含 `stop playback after` 供 Snackbar 关键词匹配） |
| `sleep_timer_set_extend_toast` | `%1$s后播完当前曲停止播放` | `Will finish current track and stop playback after %1$s` | 延长到当前曲结束提示 |
| `sleep_timer_off_toast` / `ended_toast` | 睡眠定时已关闭 / 睡眠定时结束，已暂停播放 | Sleep timer turned off / Sleep timer ended; playback paused | 睡眠定时状态反馈 |
| `custom_player_restore` | 恢复 | Restore | 自定义播放页布局恢复默认 |
| `custom_player_cover_tap` / `swipe_skip` / `cover_shadow` | 点击封面 / 滑动切歌 / 封面阴影 | Tap Cover / Swipe to Skip / Cover Shadow | 自定义面板封面选项 |
| `custom_player_auto_distribute` / `keep_slots` | 自动分布 / 保留空位 | Auto Space / Keep Slots | 隐藏按钮后的排布策略 |
| `custom_player_progress_thickness` / `spectrum_height` | 进度条粗细 / 频谱高度 | Progress Bar Thickness / Spectrum Height | 进度与频谱外观调节 |

### 均衡器、音效实验室与空间音频
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `eq_section_presets` / `global_gain` | 预设 / 全局增益 | Presets / Global Gain | 均衡器分组标题 |
| `eq_status_active` / `bypassed` | 已生效 / 已旁路 | Active / Bypassed | 均衡器运行状态 |
| `eq_my_presets` / `save_preset_action` / `reset_flat_action` | 我的预设 / 保存预设 / 归零 | My Presets / Save Preset / Reset Flat | 均衡器预设操作 |
| `sound_fx_title` | 音效实验室 | Sound FX Lab | 音效页标题 |
| `sound_fx_section_stereo` / `tone` / `reverb` / `surround` | 立体声 / 音色 / 混响 / 360° 环绕 | Stereo / Tone / Reverb / 360° Surround | 音效模块分组 |
| `sound_fx_stereo_width_title` / `bass_title` / `treble_title` | 立体声宽度 / 低音 / 高音 | Stereo Width / Bass / Treble | 立体声与音色参数 |
| `sound_fx_room_size_title` / `damping_title` / `wet_mix_title` | 房间大小 / 高频阻尼 / 湿声比例 | Room Size / High-Freq Damping / Wet Mix | 混响参数 |
| `sound_fx_surround_intensity_title` / `speed_title` | 环绕强度 / 旋转速度 | Intensity / Rotation Speed | 360° 环绕参数 |
| `sound_fx_reset_defaults` | 恢复默认 | Reset Defaults | 重置音效参数 |
| `spatial_audio_title` | 空间音频 | Spatial Audio | 空间音频页标题 |
| `spatial_audio_device_support` / `output_available` / `head_tracking` | 设备支持 / 当前输出可用 / 头部追踪 | Device Support / Available on Current Output / Head Tracking | Android Spatializer 状态项 |

### 歌曲详情、音乐库分析、元数据调试、关于与版本更新
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `song_detail_screen_title` | 歌曲详情 | Track Details | 曲目详情页标题（与 `strings_data.xml` 中的字段名 `song_detail_title` 区分） |
| `song_detail_loudness_done` / `failed` | `响度分析完成 · %1$.1f LUFS` / `响度分析失败：%1$s` | `Loudness analysis complete · %1$.1f LUFS` / `Loudness analysis failed: %1$s` | 单曲响度分析反馈 |
| `analysis_container_format` / `quality_tier` | 容器格式 / 音质分级 | Container Format / Quality Tier | 音乐库分析维度 |
| `analysis_caption_tracks` / `library_size` / `play_count` | 曲目数 / 曲库体积 / 累计播放 | Tracks / Library Size / Total Plays | 音乐库统计指标卡片 |
| `metadata_debug_title` | 元数据调试 | Metadata Debug | 元数据调试页标题 |
| `about_section_version` / `licenses` / `playback_capabilities` / `diagnostics` / `project` | 版本 / 开源许可 / 播放能力 / 诊断 / 项目 | Version / Open Source Licenses / Playback Capabilities / Diagnostics / Project | 关于页分组 |
| `about_artwork_recovery_title` / `export_diagnostics_title` | 验证封面按需恢复 / 导出诊断日志 | Verify On-Demand Artwork Recovery / Export Diagnostic Log | 诊断工具入口 |
| `about_tagline` | 极简 · 锐利 · 可定制 | Minimal · Sharp · Customizable | 关于页标语 |
| `version_update_title` | 版本与更新 | Version & Updates | 版本更新页标题 |
| `version_update_section_changelog` / `download` | 更新日志 / 下载更新 | Changelog / Download Update | 版本更新分组 |
| `version_update_up_to_date_title` / `recheck` | 已是最新版本 / 重新检查 | You’re up to date / Check Again | 最新状态与重试按钮 |

### 使用教程（`ui/screens/tutorial/`）
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `tutorial_header_brand` | MICA / 使用提示 | MICA / TIPS | 教程顶栏品牌标 |
| `tutorial_skip` / `prev` / `next` / `get_started` | 跳过 / 上一步 / 下一步 / 开始使用 | Skip / Previous / Next / Get Started | 教程引导按钮 |
| `tutorial_drawer_title` | 右滑打开侧边栏 | Swipe right for the drawer | 教程步骤 1 |
| `tutorial_zoom_title` | 双指缩放切换视图 | Pinch to change view | 教程步骤 2 |
| `tutorial_locate_title` | 长按定位当前歌曲 | Long-press to locate current track | 教程步骤 3 |
| `tutorial_menu_title` | 封面内藏更多菜单 | More actions inside the cover | 教程步骤 4 |
| `tutorial_folders_title` | 左右滑动切换目录层级 | Swipe sideways to change folder depth | 教程步骤 5 |
| `tutorial_sort_title` | 拖拽排序后再锁定 | Reorder tracks, then lock | 教程步骤 6 |
| `tutorial_scan_invite_prompt` | 正在扫描，先看看使用提示？ | Scanning… Open usage tips? | 扫描时浮条邀请提示 |

---

## 批 7a 新增术语（`ui/screens/settings/` 框架、外观、色彩弹窗、播放页、歌词、外部歌词，`strings_settings.xml`）

### 设置框架与分类（`SettingsScreen` / `SettingsCategoryList` / `SettingsNavigation` / `SettingsModels`）
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `settings_cat_appearance_title` | 外观 | Appearance | 一级分类 |
| `settings_cat_playback_title` | 播放页 | Now Playing | 一级分类 |
| `settings_cat_lyrics_title` | 歌词 | Lyrics | 一级分类 |
| `settings_cat_library_title` | 曲库与扫描 | Library & Scan | 一级分类 |
| `settings_cat_audio_title` | 音频与设备 | Audio & Devices | 一级分类 |
| `settings_cat_diagnostics_title` | 诊断与系统 | Diagnostics & System | 一级分类 |
| `settings_detail_wallpaper` / `mini_player` / `player_info` | 壁纸 / 迷你播放栏 / 信息行 | Wallpaper / Mini Player / Info Bar | 二级详情页标题 |
| `settings_detail_usb` / `remote` / `external_lyrics` | USB 独占输出 / 远程曲库 / 外部歌词 | Exclusive USB Output / Remote Library / External Lyrics | 二级详情页标题 |
| `settings_review_tutorial` | 重新查看教程 | Replay Tutorial | 设置页底部技巧入口 |
| `settings_badge_experimental` / `drawer_entry` | 实验功能 / 侧栏入口 | Experimental / Drawer | 搜索结果副标题标签 |
| `settings_theme_system` / `light` / `dark` | 跟随系统 / 浅色 / 深色 | Follow System / Light / Dark | 主题选项 |
| `settings_lyrics_mode_line` / `word` | 整行 / 逐字 | Line / Word-by-word | 迷你栏与信息行歌词模式 |
| `settings_bilingual_all` / `full` / `original` / `translation` | 全部 / 全文 / 仅原文 / 仅译文 | All / Full / Original Only / Translation Only | 双语显示选项 |
| `settings_replaygain_track` / `album` | 按曲目 / 按专辑 | By Track / By Album | ReplayGain 模式 |

### 外观、壁纸与色彩弹窗（`SettingsAppearancePanel` / `CustomWallpaperCropDialog` / `color/*`）
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `settings_appearance_accent` / `mica_bg` | 强调色 / 云母背景 | Accent Color / Mica Background | 核心视觉外观项 |
| `settings_appearance_sidebar_playlists` | 侧栏歌单样式 | Sidebar Playlist Style | 侧边栏歌单展示方式 |
| `settings_appearance_hide_status_bar` | 隐藏状态栏 | Hide Status Bar | 状态栏可见性 |
| `settings_appearance_app_icon` | 应用图标 | App Icon | 桌面图标切换 |
| `settings_wallpaper_custom_title` / `crop_title` / `overlay_title` / `blur_title` | 自定义壁纸 / 调整壁纸裁切 / 壁纸遮罩强度 / 壁纸模糊度 | Custom Wallpaper / Adjust Wallpaper Crop / Wallpaper Overlay / Wallpaper Blur | 壁纸子页选项 |
| `settings_hsv_hue` / `saturation` / `value` | 色相 / 饱和度 / 明度 | Hue / Saturation / Brightness | HSV 调色滑块 |
| `settings_color_dual` / `single` | 双色 / 单色 | Two-Tone / Solid | 自定义云母背景模式 |
| `settings_mini_player_swipe_title` / `left` / `right` | 滑动切歌 / 左滑 / 右滑 | Swipe to Skip / Swipe Left / Swipe Right | 迷你播放栏手势 |

### 播放页与信息行（`SettingsPlaybackPanel`）
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `settings_playback_special_theme` | 播放页特殊主题 | Special Player Theme | 封面流 / 拍立得 / 粒子等主题 |
| `settings_playback_cover_display` / `cover_edge_progress` | 封面显示 / 封面底边进度 | Cover Display / Cover-Edge Progress | 封面比例与底边进度条 |
| `settings_playback_music_video` / `video_cover` | 音乐 MV / 视频专辑封面 | Music Video (MV) / Video Album Cover | 同目录 MP4 匹配开关 |
| `settings_playback_layout_edit` | 进入播放页布局编辑 | Edit Player Layout | 自定义标准主题入口 |
| `settings_playback_immersive` / `immersive_lyrics` | 沉浸模式 / 沉浸时标题显示歌词 | Immersive Mode / Show Lyrics in Immersive Title | 播放页沉浸开关 |
| `settings_playback_strip_brackets` | 隐藏歌名括号内容 | Hide Bracketed Text in Titles | 展示层去括号开关 |
| `settings_playback_spectrum` | 频谱条 | Spectrum Bar | 播放页动态频谱 |
| `settings_playback_info_format` / `sample_rate` / `bitrate` / `speed` / `pitch` / `time` / `custom_text` | 格式 / 位深/采样率 / 比特率 / 速度 / 音高 / 时间 / 自定义文字 | Format / Bit Depth / Sample Rate / Bitrate / Speed / Pitch / Clock / Custom Text | 信息行字段开关 |
| `settings_playback_hires_badge` | Hi-Res 标志 | Hi-Res Badge | Hi-Res 角标样式 |

### 歌词与外部歌词（`SettingsLyricsPanel` / `ExternalLyricsSettingsPanel`）
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `settings_lyrics_page_theme` / `priority` | 歌词页主题 / 歌词优先级 | Lyrics Page Theme / Lyrics Source Priority | 歌词主题与来源优先级 |
| `settings_lyrics_section_seal` / `seal_image` / `seal_size` / `seal_opacity` / `seal_rotation` | 信笺朱印 / 朱印图片 / 朱印大小 / 朱印浓度 / 朱印旋转 | Letter Seal / Seal Image / Seal Size / Seal Opacity / Seal Rotation | 信笺主题朱印定制 |
| `settings_lyrics_global_offset` / `auto_split` / `reading` / `hide_credits` | 全局歌词偏移 / 自动拆分同行歌词 / 显示读音 / 罗马音 / 隐藏作词 / 作曲信息 | Global Lyrics Offset / Auto-Split Inline Bilingual Lyrics / Show Readings / Romaji / Hide Lyricist / Composer Credits | 通用歌词显示项 |
| `settings_lyrics_info_bar` / `notification` / `lyricon` | 信息行歌词 / 通知栏歌词 / 词幕歌词 | Info Bar Lyrics / Notification Lyrics / Lyricon Lyrics | 歌词输出渠道 |
| `settings_lyrics_word_anim` / `force_word_style` / `alignment` / `active_position` | 逐字动画 / 强制使用逐字歌词样式 / 歌词页对齐 / 当前行位置 | Word-by-Word Animation / Force Word-by-Word Style / Lyrics Alignment / Active Line Position | 经典列表样式 |
| `settings_ext_lyrics_output` / `visibility` | 外部歌词输出 / 外部歌词显示规则 | External Lyrics Output / External Lyrics Visibility | 外部悬浮/状态栏歌词总控 |
| `settings_ext_lyrics_desktop_main_size` / `status_main_size` | 桌面歌词：主歌词大小 / 状态栏歌词：原文大小 | Floating Lyrics: Main Size / Status Bar Lyrics: Original Size | 桌面歌词统一译作 Floating Lyrics |
| `settings_color_filled_title` / `settings_ext_lyrics_unfilled_title` | 已填充歌词颜色 / 未填充歌词颜色 | Filled Lyrics Color / Unfilled Lyrics Color | 逐字填充配色 |
| `settings_ext_lyrics_shadow` / `glow` | 外部歌词阴影强度 / 外部歌词发光强度 | External Lyrics Shadow / External Lyrics Glow | 外部歌词文字特效 |

## 批 7b 新增术语（音频 / USB 独占 / 曲库 / 远程曲库 / 诊断与高级设置）

### 音频与响度（`SettingsAudioPanel`）
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `settings_audio_section_normalization` | 音量标准化 | Audio Normalization | ReplayGain 与响度扫描分组 |
| `settings_audio_loudness_scan` / `scanning` | 扫描曲库响度 / 正在扫描曲库响度 | Scan Library Loudness / Scanning Library Loudness | 全曲库响度分析动作 |
| `settings_audio_channel_balance` | 左右声道平衡 | Left / Right Channel Balance | 仅共享 PCM 生效 |
| `settings_audio_auto_play_launch` | 启动时自动播放 | Auto-Play on Launch | 冷启动恢复队列播放 |
| `settings_audio_focus` | 独占音频焦点 | Exclusive Audio Focus | 开关与其他应用同时播放 |

### USB 独占与音量控制（`SettingsUsbHybridPanel` / `UsbHybridSettingsPresentation`）
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `settings_usb_section_dac` / `mode` / `strategy` | DAC 与当前输出 / 输出模式 / USB 输出策略 | DAC & Current Output / Output Mode / USB Output Policy | USB 独占核心分区 |
| `settings_usb_mode_off` / `native_dsd` | 关闭 USB 独占 / USB Native DSD（实验） | USB Exclusive Off / USB Native DSD (Experimental) | 输出模式标签 |
| `settings_usb_vol_auto` / `dac` / `digital` / `raw` | 自动 / DAC 硬件音量 / 数字音量 / 原始数字电平 | Auto / DAC Hardware Volume / Digital Volume / Raw Digital Level | USB 独占音量控制策略 |
| `settings_usb_dsd_gain` | DSD 增益补偿 | DSD Gain Compensation | -12 到 +6 dB 硬件音量补偿 |
| `settings_usb_smooth_handoff` | 硬件音量平滑接管 | Smooth Hardware Volume Handoff | 首次接管减少音量跳变 |
| `settings_usb_section_facts` / `transport` | 独占事实 / 传输状态 | Exclusive Facts / Transport Status | usbfs/signalExact 与实时遥测 |
| `settings_usb_action_retry` / `export` / `import_quirk` | 授权并重试 / 导出 USB 诊断 / 导入 DAC 兼容配置 | Authorize & Retry / Export USB Diagnostics / Import DAC Quirk Config | 维护与诊断动作 |

### 曲库、文件夹、排除目录与艺人拆分（`SettingsLibraryPanel` 及 3 个弹窗）
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `settings_library_remote_sidebar` | 在侧边栏显示远程曲库 | Show Remote Library in Drawer | 侧边栏入口开关 |
| `settings_library_folders` / `rescan` / `scan_system` | 曲库文件夹 / 重新扫描曲库 / 扫描系统媒体库 | Library Folders / Rescan Library / Scan System Music Library | SAF 多文件夹直扫与 MediaStore |
| `settings_library_excluded` | 排除文件夹 | Excluded Folders | 忽略扫描的目录列表 |
| `settings_library_min_duration` | 最小曲目时长 | Minimum Track Duration | 过滤铃声与短提示音 |
| `settings_library_deep_probe` | 深度音频与封面分析 | Deep Audio & Cover Analysis | 高精度探测开关 |
| `settings_library_artist_split` | 艺人拆分 | Artist Splitting | 分隔符与白名单规则 |

### 远程曲库（`RemoteMusicSettingsPanel`）
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `settings_remote_auto_sync` | 自动同步 | Auto Sync | Navidrome/Emby/WebDAV 定时同步 |
| `settings_remote_test_connection` / `browse_folders` / `sync_library` / `stop_sync` | 测试连接 / 浏览文件夹 / 同步曲库 / 停止同步 | Test Connection / Browse Folders / Sync Library / Stop Sync | 远程音源操作 |
| `settings_remote_update_credentials` / `delete_source` | 更新凭据 / 删除音源 | Update Credentials / Delete Source | 加密凭据与音源清理 |
| `settings_remote_anonymous` | 匿名访问 | Anonymous Access | SMB/WebDAV 匿名模式 |

### 诊断与高级设置（`SettingsAdvancedPanel`）
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `settings_diag_offload` | 硬件音频卸载（Offload） | Hardware Audio Offload | 系统 DSP 省电播放 |
| `settings_diag_detailed_master` | 启用详细诊断日志 | Enable Detailed Diagnostics | 分域日志总开关 |
| `settings_diag_domain_playback` / `audio` / `usb` / `ui` | 播放与媒体会话 / 音频链路 / USB 与设备 / 界面与渲染 | Playback & Media Session / Audio Pipeline / USB & Devices / UI & Rendering | 诊断日志域 |
| `settings_diag_spatial_audio` | 系统空间音频 | System Spatial Audio | Spatializer 与头部追踪诊断 |
| `settings_diag_app_settings` | 系统权限与应用信息 | System Permissions & App Info | 跳转系统应用设置页 |

## 批 7c：`SettingsSearchIndex` 双语搜索索引（`strings_settings.xml`）

### 搜索专用标题、前置条件与关键词约定
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `settings_search_title_info_custom_text` | 信息行：自定义文字 | Info Bar: Custom Text | 搜索结果中区分信息行子项 |
| `settings_search_title_cover_display` | 封面显示方式 | Cover Display Mode | 标准/相纸/黑胶等封面裁切模式 |
| `settings_search_title_immersive_lower` | 沉浸模式（自动隐藏下半部分） | Immersive Mode (Auto-Hide Controls) | 播放页自动隐藏控制区 |
| `settings_search_title_polaroid_lyrics` | 沉浸时标题显示歌词 | Show Lyrics in Title (Immersive) | 相纸主题专属走马灯歌词 |
| `settings_search_title_notification_lyrics` | 通知栏歌词与车载蓝牙歌词 | Notification & Car Bluetooth Lyrics | 合并后的通知/蓝牙歌词入口 |
| `settings_search_title_letter_custom_bg` | 信纸自定义图片背景 | Letter Custom Background Image | 信纸主题自定义底图 |
| `settings_search_avail_wallpaper` | 请先选择自定义壁纸 | Select a custom wallpaper first | 壁纸模糊/遮罩前置条件 |
| `settings_search_avail_notification` | 车载蓝牙兼容为实验功能，与通知栏歌词共用开关，受系统通知与 MediaSession 支持限制 | Car Bluetooth compatibility is experimental; shares the same toggle as Notification Lyrics and depends on system notification and MediaSession support | 通知/车机歌词可用性说明 |
| `settings_search_avail_external_lyrics` | 需悬浮窗权限；桌面歌词与状态栏歌词互斥 | Requires overlay permission; Floating Lyrics and Status Bar Lyrics are mutually exclusive | 外部歌词前置条件 |
| `settings_search_avail_classic_only` | 仅经典列表主题 | Classic List theme only | 经典歌词专属项提示 |
| `settings_search_avail_sound_fx` | 默认关闭，仅共享 PCM 生效；非中性参数启用软件 DSP 并停用卸载，USB 独占不生效 | Off by default; Shared PCM only. Non-neutral settings enable software DSP and disable offload; bypassed by USB Exclusive | 音效实验室生效范围 |
| `settings_search_avail_usb_exclusive` | 支持单台已连接 USB Audio 输出设备，点击进入音频与设备内专属子页 | Supports a single connected USB Audio output device; opens dedicated subpage under Audio & Devices | USB 独占子页说明 |
| `settings_search_kw_*`（88 项） | 保留全部中文同义词与英文缩写（如 `EQ` / `DoP` / `SMB` / `WebDAV` / `Offload`） | 全量英文同义词与缩写（如 `floating lyrics` / `overlay` / `layout editor` / `reverb` / `car bluetooth` / `marquee` / `romaji`） | 按当前语言动态检索，纯 JVM 单测覆盖中英双语 |

## 批 8：数据层残余清零、Locale 守卫修复与全量回归（`strings_data.xml`）

> 本批将残余硬编码中文基线从 **31 文件 / 175 处** 收口至 **0 文件 / 0 处**，全量 8 批英文国际化迁移完成。

### 资源导入、歌单、扫描与远程同步（`strings_data.xml`）
| Resource Key | 中文（`values-zh`） | English（`values`） | 说明 |
| --- | --- | --- | --- |
| `font_import_invalid` / `badge_import_invalid` / `seal_import_invalid` / `playlist_cover_import_invalid` | 无效的字体文件 / 无效的图标文件 / 无效的印章图片 / 无效的封面图片 | Invalid font file / Invalid badge file / Invalid seal image / Invalid cover image | 字体/Hi-Res 徽章/信笺印章/歌单封面导入校验 |
| `playlist_error_empty_name` / `duplicate_name` | 歌单名不能为空 / 已存在同名歌单 | Playlist name cannot be empty / A playlist with this name already exists | 歌单创建与重命名校验 |
| `folder_summary_two` / `folder_summary_many` | `%1$s、%2$s` / `%1$s、%2$s 等 %3$d 个文件夹` | `%1$s, %2$s` / `%1$s, %2$s & %3$d folders` | 多曲库文件夹摘要格式 |
| `quality_tier_other` | 其他 | Other | 曲库音质分析「其他」层级（代码层常量 `TIER_OTHER = "OTHER"`） |
| `scan_error_folder_incomplete` / `device_incomplete` | 目录扫描不完整，已保留原有曲库 / 媒体库读取不完整，已保留原有曲库 | Folder scan incomplete; kept existing library / Media library read incomplete; kept existing library | 扫描失败闭环（Fail-closed）提示 |
| `scan_summary_no_new_device_tracks` | 扫描完成，未发现新歌曲；若新下载文件未出现，请在设置中改用「曲库文件夹」直扫 | Scan complete, no new tracks found. If newly downloaded files are missing, switch to Library Folders in Settings. | MediaStore 扫描无新增时的引导 |
| `scan_error_saf_reselect_required` | 当前文件夹已失效或权限已变更，请重新选择曲库文件夹 | The selected folder is unavailable or permissions changed. Please reselect your library folder. | SAF 目录权限失效提示 |
| `remote_sync_stopped` / `remote_sync_connecting` / `remote_sync_completed` | 同步已停止 / 正在连接… / 同步完成 | Sync stopped / Connecting… / Sync complete | Navidrome/Emby/WebDAV 同步状态 |
| `smb_error_auth` / `stale` / `protocol` / `read_failed` | 登录失败，请检查账号密码或匿名访问权限 / 连接配置已变更，请刷新 / 共享目录或路径不可用 / 读取失败，请检查网络后重试 | Sign-in failed. Check credentials or anonymous access permissions. / Connection settings changed. Please refresh. / Share or folder unavailable / Read failed. Check network and try again. | SMB 浏览器错误提示 |
| `probe_error_open_audio` | 无法打开音频文件 | Unable to open audio file | 音频元数据探测打开失败提示 |

### 非 UI CJK 识别白名单与存储哨兵
- **白名单（3 文件 / 25 处）**：`LyricDisplayRows.kt`（LRC 中英混排断行）、`LyricsMetadataFilter.kt`（歌词元信息正则过滤，如作词/作曲/编曲）、`AudioEnvironmentDiagnostics.kt`（系统/OEM 蓝牙与 DAC 诊断关键字匹配）——均属语言/文本匹配逻辑而非 UI 文案，已登记至 `HardcodedChineseAuditTest.allowlistedFiles`。
- **落库哨兵（7 文件 / 20 处）**：`ExternalAudioOpen.kt`、`ArtistNames.kt`、`VideoCoverMatcher.kt`、`AudioMetadataProbe.kt`、`DeviceShadowProbeDraftReader.kt`、`FolderScanner.kt`、`MediaStoreScanner.kt` 统一引用 `MetadataSentinels.PERSISTED_*`，保持数据库与历史缓存 100% 兼容。








