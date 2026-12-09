package zephyr.app.frp.manager.server.runtime;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * 「用户手动停止过」的档案登记表。
 *
 * 为什么需要单独一个组件：
 * 1) 自启守护（{@link AutoStartWatchdog}）每 5 分钟检查一次标记自启的档案是否在运行，
 *    如果不管手动停止就会把用户刚停掉的进程又拉起来——用户会觉得「停不掉」；
 * 2) 这里只记内存、不落库：语义是「本次管理台运行期间不要再自动拉起它」，
 *    手动点「运行」或重启管理台即自动恢复守护（重启后本来就该按自启规则拉起）；
 * 3) 进程管理器与守护器都要读写它，做成独立 bean 可避免两者互相依赖成环。
 *
 * @author BREEZE
 */
@Component
public class ManualStopRegistry {

    /** 档案 id 集合（并发安全，读多写少的典型用法） */
    private final Set<Long> manuallyStopped = ConcurrentHashMap.newKeySet();

    /** 用户手动停止了这套档案：记下来，心跳不再自动拉起 */
    public void markStopped(long profileId) {
        manuallyStopped.add(profileId);
    }

    /** 用户手动启动了这套档案（或自启已关闭）：解除登记 */
    public void clear(long profileId) {
        manuallyStopped.remove(profileId);
    }

    /** 这套档案本次运行期间是否被手动停止过 */
    public boolean isManuallyStopped(long profileId) {
        return manuallyStopped.contains(profileId);
    }
}
