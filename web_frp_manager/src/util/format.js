/**
 * 展示用的纯格式化函数：图表与表格共用，避免各页面各写一份。
 */

/**
 * 字节数 → 可读文本（B / KB / MB / GB）。
 * 小于 1 KB 显示整数 B；其余保留 1 位小数，避免表格里出现一长串数字。
 */
export function formatBytes(value) {
  const bytes = Number(value);
  if (!Number.isFinite(bytes) || bytes <= 0) {
    return "0 B";
  }
  const units = ["B", "KB", "MB", "GB", "TB"];
  let index = 0;
  let size = bytes;
  while (size >= 1024 && index < units.length - 1) {
    size /= 1024;
    index += 1;
  }
  return index === 0 ? `${Math.round(size)} B` : `${size.toFixed(1)} ${units[index]}`;
}

/** 数字千分位（连接数、代理数等统计值） */
export function formatNumber(value) {
  const number = Number(value);
  return Number.isFinite(number) ? number.toLocaleString("zh-CN") : "0";
}
