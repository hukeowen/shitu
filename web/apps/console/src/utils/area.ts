/**
 * 省 / 市 / 区县三级选择的数据与换算（项目的工作区域，D-65：匹配的通勤和外派规则靠它）。
 * 数据包 element-china-area-data 比较大，用到时再加载。
 *
 * 存到后端的是中文名（和求职者端答题选的区域同一套叫法，后端比较时会忽略结尾的「省 / 市 / 区 / 县」）：
 * - 直辖市：数据里第二级是「市辖区 / 县」，城市存直辖市本身（北京市 / 北京市 / 朝阳区）
 * - 省直辖县级市：第二级是「省直辖县级行政区划」，城市存县级市本身（湖北省 / 仙桃市 / 仙桃市）
 */
export interface AreaNode {
  value: string
  label: string
  children?: AreaNode[]
}

let cache: Promise<AreaNode[]> | null = null
export function loadAreaTree(): Promise<AreaNode[]> {
  if (!cache) {
    cache = import('element-china-area-data')
      .then((m) => m.pcaTextArr as AreaNode[])
      .catch((e) => {
        cache = null
        throw e
      })
  }
  return cache
}

/** 第二级不是真正的城市（直辖市的「市辖区 / 县」、省直辖县级行政区划） */
const pseudoCity = (name: string) => name === '市辖区' || name === '县' || name.includes('直辖县级')

/** 选中的三级路径 → 要保存的省 / 市 / 区县 */
export function pathToArea(path: string[]): { province: string; city: string; district: string } {
  const [province = '', second = '', district = ''] = path
  let city = second
  if (second === '市辖区' || second === '县') city = province
  else if (pseudoCity(second)) city = district
  return { province, city, district }
}

/** 名称比较：忽略首尾空格和结尾的「省 / 市 / 区 / 县」（与后端 MatchScorer.sameName 一致） */
function strip(s: string): string {
  const t = s.trim()
  return t.length > 2 && /[省市区县]$/.test(t) ? t.slice(0, -1) : t
}
const same = (a?: string | null, b?: string | null) => !!a && !!b && strip(a) === strip(b)

/**
 * 已保存的省 / 市 / 区县（可能是手填的「苏州」「昆山」这种简称，省份可能没填）→ 三级路径；对不上返回 null，让用户重新选。
 * 县级市被填在「城市」里的（城市 = 昆山，区县为空或也是昆山）也能对上。
 */
export function areaToPath(tree: AreaNode[], province?: string | null, city?: string | null, district?: string | null): string[] | null {
  if (!city && !district) return null
  const provinces = province ? tree.filter((p) => same(p.label, province)) : tree
  const hits: string[][] = []
  for (const p of provinces) {
    for (const c of p.children ?? []) {
      const cityHit = same(c.label, city) || (pseudoCity(c.label) && (same(p.label, city) || !city))
      for (const d of c.children ?? []) {
        // 正常情况：市对上、区县对上
        if (cityHit && same(d.label, district)) hits.push([p.value, c.value, d.value])
        // 省直辖县级市存成了 城市 = 区县 = 县级市
        else if (pseudoCity(c.label) && same(d.label, city) && (!district || same(d.label, district))) hits.push([p.value, c.value, d.value])
        // 县级市填在了「城市」里，区县没填或填的也是它
        else if (same(d.label, city) && (!district || same(d.label, district))) hits.push([p.value, c.value, d.value])
      }
    }
  }
  // 只有唯一对得上的才用，重名（如多个省都有的「城区」）让用户自己选
  return hits.length === 1 ? hits[0] : null
}
