package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun RobotManualDialog(
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6750A4))
            ) {
                Text("关闭说明书")
            }
        },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.MenuBook,
                    contentDescription = null,
                    tint = Color(0xFF6750A4),
                    modifier = Modifier.size(28.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = "小Ai机器人使用说明书",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF1D192B)
                )
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(400.dp)
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    ManualSection(
                        title = "一、硬件功能与基础操作",
                        content = "• 开关机：“开机键”在后腰部，长按5秒开机，语音说“小Ai 小Ai, 关机”可自动关机。\n" +
                                "• 外观与重量：半人形轮式机器人，高80cm，白色主体，ABS树脂外壳，约12公斤，内存26G。\n" +
                                "• 主要部件：高清触摸屏腹部，可活动关节（颈部2个、左右手臂2个、移动轮2个）。\n" +
                                "• 触摸区域（6个）：头顶2个、左右耳朵2个、肚子1个、屁股1个（不同触摸触发趣味语音反应）。\n" +
                                "• 背部插孔：电源开关、HDMI输出、TF卡槽、DC充电口、USB接口（支持U盘插入安装课件App）。"
                    )
                }

                item {
                    ManualSection(
                        title = "二、软件与语音指令功能",
                        content = "• 激活指令：对机器人说“小Ai 小Ai”即可唤醒并执行下一步指令。\n" +
                                "• 移动指令：“前进一步”、“后退一步”、“左转90度”、“右转90度”、“原地转圈一周”。\n" +
                                "• 动作指令：“抬头45度”、“举双手180度”、“举右手”、“举左手”。\n" +
                                "• 学习与娱乐：“播放音乐”（连接酷我音乐）、“跳舞”（播放小苹果等内置音乐）、随机聊天与问答。\n" +
                                "• 常用实用指令：“打开应用中心”、“打开相册”、“声音小点”、“今天几号”、“今天天气怎样”、“1+1=？”。"
                    )
                }

                item {
                    ManualSection(
                        title = "三、U盘课件播放与应用中心",
                        content = "• U盘安装应用：将App/课件放入U盘，背后USB接口接入U盘，语音唤醒“小Ai小Ai”，打开U盘目录即可安装。\n" +
                                "• 应用卸载：长按图标出现对话框“是否卸载”，点击确定即可。\n" +
                                "• 设置项：支持音量与亮度手动调节、实时抓拍定时设置、WLAN网络配置、高级选项（闹钟、蓝牙、存储与多屏HDMI输出设置）。"
                    )
                }

                item {
                    ManualSection(
                        title = "四、注意事项与保修条例",
                        content = "• 注意事项：请勿靠近热源、水源或潮湿地方；请勿敲击、摇晃或碰撞本产品；初次使用请完全充电；请在WiFi范围内使用。\n" +
                                "• 保修服务：购机日起7日至15日内出现质量问题可更换同款；自购机日起一年内主机免费保修。"
                    )
                }
            }
        },
        shape = RoundedCornerShape(24.dp),
        containerColor = Color(0xFFFEF7FF)
    )
}

@Composable
fun ManualSection(title: String, content: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFFF3EDF7), RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        Text(
            text = title,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF21005D)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = content,
            fontSize = 14.sp,
            color = Color(0xFF49454F),
            lineHeight = 20.sp
        )
    }
}
