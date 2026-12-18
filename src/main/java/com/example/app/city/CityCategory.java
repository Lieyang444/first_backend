package com.example.app.city;

/**
 * 城市分类的<b>封闭六值</b>（change: add-city-module，spec「分类是应用层封闭枚举」）。
 *
 * <p>库内 {@code cities.category} 与契约里 {@code category} 的取值同源于此，不在别处再写一份
 * 字面量。{@code V6__city_module.sql} 刻意<b>不</b>给该列加 {@code CHECK}——合法域写进列尾注释、
 * 校验归应用层（{@code database-conventions} §0 的责任拆分，{@code V2} 的 {@code status} 列同构）：
 * 加了 CHECK 会让"表外值"在两个库报出完全不同的错误文本，同一份测试在两库下断不了同一个形状。
 *
 * <p>本域因此有两道闸，各咬不同的时机：
 * <ul>
 *   <li><b>筛选参数</b>由 {@link CityService} 判——它要吐 422 {@code UNKNOWN_CATEGORY} 给调用方，
 *       所以走的是 {@link #known(String)} 而不是 {@link #fromWire}（后者抛的是异常，
 *       拿异常当参数校验的控制流会让 advice 与 service 抢同一份分诊职责）；</li>
 *   <li><b>库里已存在的行</b>由 {@link #fromWire} 判——它抛 {@link IllegalArgumentException}
 *       并冒 500，因为能写进表外值的唯一路径是"有人绕过应用直接改库"，
 *       那不是调用方的错、不该伪装成 4xx，更不该静默读成某个合法分类。</li>
 * </ul>
 *
 * <p>大小写敏感：合法域是六个<b>小写</b>拼写，{@code Historic} 判红而不是读成
 * {@link #HISTORIC}。宽容解析会让同一个分类有两个对外标识，日后筛选与统计各认一半。
 */
public enum CityCategory {

    HISTORIC("historic"),
    MODERN("modern"),
    NATURE("nature"),
    COASTAL("coastal"),
    FOOD("food"),
    FRONTIER("frontier");

    private final String wire;

    CityCategory(String wire) {
        this.wire = wire;
    }

    /** 契约与库内共用的稳定拼写；出参也必须吐它而不是枚举名。 */
    public String wire() {
        return wire;
    }

    /** 是否为合法域内的值。给参数校验用，不抛。 */
    public static boolean known(String value) {
        for (CityCategory candidate : values()) {
            if (candidate.wire.equals(value)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 读库时的反解析。未知值不静默兜底成任何一个合法值：把被改坏的行读成 {@link #HISTORIC}
     * 会让它永久伪装成正常数据且毫无症状。两个方向都必须是异常。
     */
    public static CityCategory fromWire(String value) {
        for (CityCategory candidate : values()) {
            if (candidate.wire.equals(value)) {
                return candidate;
            }
        }
        throw new IllegalArgumentException("unknown city category: " + value);
    }
}
