/**
 * 与后端 DTO 一一对应的类型（Sprint 1）。枚举值为英文常量，中文名统一从 /api/v1/dict 取（useDict）。
 * 时间字段为 ISO 字符串（北京时间，不带时区）：LocalDateTime → "2026-11-06T10:19:04.887"，LocalDate → "2026-11-06"。
 * 后端省略 null 字段（Jackson non_null），可选字段用 ?: 表示。
 */

export interface PageResult<T> {
  records: T[]
  total: number
  page: number
  pageSize: number
}

export interface Captcha {
  captchaId: string
  /** data:image/png;base64,... 可直接作为 <img src> */
  imageBase64: string
}

export interface SmsSendResult {
  retryAfterSeconds: number
  /** 仅本地开发（Mock 短信通道）返回 */
  devCode?: string
}

export interface TokenResponse {
  accessToken: string
  expiresIn: number
}

// ------------------------------------------------------------------ 枚举

export type UserStatus = 'GUEST' | 'PUBLIC_SEEKING' | 'PRIVATE_PENDING' | 'PENDING_INTERVIEW' | 'PENDING_CONFIRM' | 'EMPLOYED'
export type DomainTag = 'PUBLIC' | 'PRIVATE' | 'TEMP_PRIVATE'
export type MatchScope = 'NONE' | 'ALL_PLATFORM' | 'OWN_COMPANY' | 'INTERNAL_TRANSFER_ONLY' | 'LOCKED'
export type ChannelType = 'COMPANY_QR' | 'EMPLOYEE_SHARE' | 'ORGANIC' | 'BRAND_AD' | 'ROSTER_IMPORT'
export type TenantRole = 'SITE' | 'BROKER' | 'PM' | 'OWNER'
export type OpsRole = 'SUPER' | 'OPERATOR' | 'FINANCE' | 'RISK'
export type CompanyStatus = 'PENDING_AUDIT' | 'REJECTED' | 'NORMAL' | 'THROTTLED' | 'BANNED' | 'DEREGISTERED' | 'BANKRUPT'
export type MemberStatus = 'NORMAL' | 'DISABLED'
export type ProjectStatus = 'ACTIVE' | 'CLOSED'
export type ClientContractStatus = 'PENDING' | 'APPROVED' | 'REJECTED'
export type JobStatus = 'PENDING_AUDIT' | 'REJECTED' | 'RECRUITING' | 'PAUSED' | 'OFFLINE' | 'FORCE_OFFLINE'
/**
 * 工种（D-65 扩充为 12 个，中文名取字典 JobType）：电子厂组装 / 包装、普工、汽配 / 机械操作、质检 / 品管、食品加工、
 * 物流分拣、仓库 / 叉车、餐饮服务、保洁 / 保安、建筑 / 装修、纺织 / 服装、其他。
 */
export type JobType =
  | 'ELECTRONICS'
  | 'GENERAL'
  | 'MACHINING'
  | 'QC'
  | 'FOOD'
  | 'LOGISTICS'
  | 'WAREHOUSE'
  | 'CATERING'
  | 'CLEANING_SECURITY'
  | 'CONSTRUCTION'
  | 'TEXTILE'
  | 'OTHER'
// ---- D-65 岗位结构化标签（中文名都在字典里，同名） ----
/** 站坐：站班 / 坐班 / 站坐结合 */
export type StandType = 'STAND' | 'SIT' | 'MIXED'
/** 体力强度：轻 / 中 / 重 */
export type PhysicalLevel = 'LOW' | 'MEDIUM' | 'HIGH'
/** 加班要求：不加班 / 偶尔加班 / 每天加班约 2 小时 / 周末加班 / 加班较多 */
export type OvertimeReq = 'NONE' | 'OCCASIONAL' | 'DAILY_2H' | 'WEEKEND' | 'HIGH'
/** 住宿条件：不提供 / 提供（不收费）/ 提供（收费）/ 不提供宿舍但有租房补助 / 待确认 */
export type DormType = 'NONE' | 'PROVIDED_FREE' | 'PROVIDED_PAID' | 'SUBSIDY' | 'UNKNOWN'
/** 餐饮条件：不提供 / 提供工作餐 / 有餐费补助 / 有食堂（自费）/ 待确认 */
export type MealType = 'NONE' | 'FREE_MEAL' | 'MEAL_SUBSIDY' | 'CANTEEN' | 'UNKNOWN'
/** 最晚到岗要求：急招（随时到岗）/ 一周内 / 一个月内 / 可协商 */
export type LatestArrival = 'ANYTIME' | 'WITHIN_WEEK' | 'WITHIN_MONTH' | 'FLEXIBLE'
/** 发薪方式：日结 / 周结 / 月结 / 混合 */
export type PayFrequency = 'DAILY' | 'WEEKLY' | 'MONTHLY' | 'MIXED'
/** 薪资结构的组成部分（多选，只说明由哪几部分组成，不含金额）：底薪 / 计件 / 加班费 / 夜班津贴 / 绩效 / 全勤 */
export type SalaryPart = 'BASE' | 'PIECE' | 'OVERTIME' | 'NIGHT_ALLOWANCE' | 'PERFORMANCE' | 'ATTENDANCE'
export type ShiftType = 'DAY' | 'NIGHT' | 'TWO_SHIFT' | 'LONG_DAY'
/** 公司后台岗位按钮 */
export type JobTenantAction = 'EDIT' | 'QUOTA' | 'PAUSE' | 'RESUME' | 'OFFLINE'
/** 平台岗位审核按钮 */
export type JobOpsAction = 'APPROVE' | 'REJECT' | 'FORCE_OFFLINE'

export interface DictItem {
  value: string
  label: string
}
export type Dict = Record<string, DictItem[]>

// ------------------------------------------------------------------ C 端

export interface SeekerProfile {
  userId: string
  phoneMasked: string
  status: UserStatus
  domainTag: DomainTag
  matchScope: MatchScope
  canStartMatching: boolean
  /** 当前归属公司（私域时） */
  boundCompanyName?: string
  sourceIsPlatform: boolean
  kycStatus: string
  registeredAt: string
  /** 私域 24h 响应窗口截止时间 */
  responseDeadline?: string
}

export interface SeekerLoginResponse extends TokenResponse {
  newUser: boolean
  profile: SeekerProfile
}

export interface ChannelInfo {
  valid: boolean
  channelType?: ChannelType
  /** 邀请方公司简称（公司码时） */
  companyName?: string
}

// ------------------------------------------------------------------ 公司后台

export interface TenantLoginResponse {
  status: 'OK' | 'NOT_MEMBER'
  accessToken?: string
  expiresIn?: number
  /** NOT_MEMBER 时返回，30 分钟内凭此上传执照、提交入驻申请（请求头 X-Onboarding-Ticket） */
  onboardingTicket?: string
  phoneMasked?: string
}

export interface CompanyView {
  companyId: string
  name: string
  shortName?: string
  unifiedCreditCode: string
  dispatchLicenseNo?: string
  /** 文件 key，查看用 fetchFileUrl */
  licenseFiles?: string[]
  contactName: string
  /** 老板 / 平台看到完整号码，其他角色脱敏 */
  contactPhone?: string
  status: CompanyStatus
  statusRemark?: string
  auditRemark?: string
  submittedAt?: string
  auditedAt?: string
  onboardDate?: string
  freePeriodEnd?: string
  creditScore?: number
  penaltyLevel?: number
  createdAt: string
}

export interface ApplyCompanyRequest {
  name: string
  shortName?: string
  unifiedCreditCode: string
  dispatchLicenseNo?: string
  licenseFiles: string[]
  contactName: string
}

export interface TenantMe {
  memberId: string
  name: string
  phoneMasked: string
  roles: TenantRole[]
  /** 权限点，控制菜单 / 按钮显示（与后端角色校验一致） */
  permissions: string[]
  company: CompanyView
  /** 公司是否可正常使用业务功能（正常 / 限流）；false 时只显示入驻进度页 */
  operational: boolean
}

export interface ProjectRef {
  projectId: string
  name: string
}

export interface MemberView {
  memberId: string
  name: string
  phoneMasked: string
  roles: TenantRole[]
  projects: ProjectRef[]
  status: MemberStatus
  lastLoginAt?: string
  createdAt: string
}

export interface MemberRequest {
  name: string
  /** 仅新增时必填，创建后不可修改 */
  phone?: string
  roles: TenantRole[]
  projectIds: string[]
}

export interface ProjectView {
  projectId: string
  name: string
  clientId: string
  clientName?: string
  contractId?: string
  province?: string
  city: string
  district?: string
  address: string
  lng?: number
  lat?: number
  status: ProjectStatus
  /** 该甲方是否有审核通过且在有效期内的合同（false 时不能发岗位） */
  contractEffective: boolean
  createdAt: string
}

export interface ProjectRequest {
  name: string
  clientId: string
  contractId?: string
  province?: string
  city: string
  district?: string
  address: string
  lng?: number
  lat?: number
}

export interface ClientView {
  clientId: string
  name: string
  unifiedCreditCode?: string
  city?: string
}

export interface ContractView {
  contractId: string
  companyId: string
  companyName?: string
  clientId: string
  clientName?: string
  fileKey: string
  validFrom: string
  validTo: string
  auditStatus: ClientContractStatus
  auditRemark?: string
  auditedAt?: string
  createdAt: string
  /** 审核通过且今天在有效期内 */
  effective: boolean
}

export interface ChannelItem {
  code: string
  /** 二维码内容，前端用它生成二维码图片 */
  url: string
  /** 公司码 / 成员码 / 项目码 */
  kind: 'COMPANY' | 'MEMBER' | 'PROJECT'
  name: string
  memberId?: string
  memberName?: string
  projectId?: string
  projectName?: string
  status: 'ACTIVE' | 'DISABLED'
  createdAt: string
  visits: number
  registrations: number
}

export interface UploadedFile {
  key: string
  name: string
  size: number
}

export interface JobView {
  jobId: string
  companyId: string
  /** 仅平台中台返回 */
  companyName?: string
  projectId: string
  projectName?: string
  city?: string
  clientId: string
  clientName?: string
  title: string
  /** 主工种 = jobTags[0]（兼容旧页面；新页面请用 jobTags） */
  jobType: JobType
  /** 工种标签（1–5 个） */
  jobTags: JobType[]
  factoryJob: boolean
  /** 月综合到手工资区间 */
  salaryMin: number
  salaryMax: number
  payFrequency?: PayFrequency
  /** 薪资结构（旧岗位迁移后为空数组，编辑时必须补） */
  salaryStructure: SalaryPart[]
  shiftType: ShiftType
  standType?: StandType
  physicalLevel?: PhysicalLevel
  overtimeReq?: OvertimeReq
  dormType?: DormType
  /** 由 dormType 推出：PROVIDED_FREE / PROVIDED_PAID 为 true（只读） */
  dormProvided: boolean
  dormRoomSize?: number
  dormAircon?: boolean
  dormPrivateBath?: boolean
  mealType?: MealType
  /** 由 mealType 推出：FREE_MEAL 为 true（只读） */
  mealProvided: boolean
  minWorkYears: number
  /** 年龄要求 18–60 */
  ageMin: number
  ageMax: number
  latestArrival?: LatestArrival
  newbieFriendly?: boolean
  trainingProvided?: boolean
  /** 结构化标签是否齐全；false 的岗位不进推荐池（只可能出现在迁移前的旧数据上） */
  tagsComplete: boolean
  duties: string
  benefits?: string
  requiredDocuments?: string[]
  notes?: string
  interviewAddress: string
  interviewTimeDesc?: string
  quotaTotal: number
  quotaRemaining: number
  quotaOccupied: number
  status: JobStatus
  /** 驳回 / 强制下架说明 */
  auditRemark?: string
  submittedAt?: string
  postedAt?: string
  lastInfoUpdateAt?: string
  createdAt: string
  /** 后端给出的可用操作，前端据此显示按钮（公司后台为 JobTenantAction，平台为 JobOpsAction） */
  allowedActions: string[]
}

/**
 * 建岗 / 编辑岗位（D-65）。结构化标签全部必填，缺任意一项后端拒绝（JOB_FIELD_INVALID），
 * message 形如「岗位标签还没填完整，缺：站坐类型、最晚到岗要求。补齐后才能提交审核」，直接展示即可。
 * 其它校验：salaryMin ≤ salaryMax；ageMin ≤ ageMax 且都在 18–60（不传默认 18 / 45）。
 * 不再接收 dormProvided / mealProvided（由 dormType / mealType 推出）。
 */
export interface JobRequest {
  projectId: string
  title: string
  /** 工种标签，1–5 个；第一个作为主工种 */
  jobTags: JobType[]
  /** @deprecated 兼容旧页面：没传 jobTags 时当作唯一的工种标签 */
  jobType?: JobType
  factoryJob?: boolean
  /** 月综合到手工资区间（元） */
  salaryMin: number
  salaryMax: number
  payFrequency: PayFrequency
  /** 至少选 1 项 */
  salaryStructure: SalaryPart[]
  shiftType: ShiftType
  standType: StandType
  physicalLevel: PhysicalLevel
  overtimeReq: OvertimeReq
  dormType: DormType
  /** dormType 为 PROVIDED_FREE / PROVIDED_PAID 时才有意义 */
  dormRoomSize?: number
  dormAircon?: boolean
  dormPrivateBath?: boolean
  mealType: MealType
  minWorkYears?: number
  ageMin?: number
  ageMax?: number
  latestArrival: LatestArrival
  newbieFriendly: boolean
  trainingProvided: boolean
  duties: string
  benefits?: string
  requiredDocuments?: string[]
  notes?: string
  interviewAddress: string
  interviewTimeDesc?: string
  quotaTotal: number
}

export interface JobAuditRecord {
  action: 'SUBMIT' | 'APPROVE' | 'REJECT' | 'FORCE_OFFLINE'
  remark?: string
  operatorId: string
  createdAt: string
}

// ------------------------------------------------------------------ 平台中台

export interface OpsLoginResponse extends TokenResponse {
  mustChangePassword: boolean
}

export interface AdminView {
  adminId: string
  username: string
  displayName: string
  roles: OpsRole[]
  status: MemberStatus
  mustChangePassword: boolean
  lastLoginAt?: string
  createdAt: string
}

export interface OpsPending {
  companies: number
  contracts: number
  jobs: number
}

export interface CompanyDetail {
  company: CompanyView
  members: MemberView[]
  contracts: ContractView[]
}

export interface OpsJobDetail {
  job: JobView
  /** 平台真实权重（R-14，仅平台可见） */
  matchWeight: number
  audits: JobAuditRecord[]
  /** 该公司与该甲方的合作合同 */
  contracts: ContractView[]
}

export interface AuditLogEntry {
  id: number
  actorDomain: 'SEEKER' | 'TENANT' | 'OPS' | 'SYSTEM'
  actorId?: string
  companyId?: string
  action: string
  targetType?: string
  targetId?: string
  /** JSON 字符串 */
  detail?: string
  ip?: string
  traceId?: string
  createdAt: string
}

// ------------------------------------------------------------------ Sprint 2：问薪、实名、报名、消息

export type ApplicationStatus = 'PENDING_INTERVIEW' | 'PENDING_CONFIRM' | 'EMPLOYED' | 'CANCELLED' | 'TIMEOUT' | 'INTERVIEW_FAILED' | 'NO_SHOW'

export interface QuizOption {
  code: string
  label: string
  /** 选项副标题，如「正常加班」 */
  sub?: string
  value?: string
  min?: number
  max?: number
  /** 选中后需要选择城市（旧题库的地域锁定题） */
  needRegion?: boolean
}

/**
 * JUDGE 判断题 / CHOICE 单选 / NUMBER 数字题（年龄）/ MATRIX 矩阵题（每行 接受 / 不接受 / 看情况）/
 * MULTI 多选（工种）/ AREA 区域选择（省、市、区县必选，镇街选填）。
 */
export type QuizQuestionType = 'JUDGE' | 'CHOICE' | 'NUMBER' | 'MATRIX' | 'MULTI' | 'AREA'

/** 矩阵题固定三列 */
export type MatrixChoice = 'ACCEPT' | 'REJECT' | 'DEPENDS'

/**
 * 这一行小题什么时候出现：前面 profileField = field 的那道题，
 * 选中了 codes 里的任意一个（codes 有值时），并且没有选 notCodes 里的任何一个（notCodes 有值时）。
 * 不出现的小题不用答，带了答案后端也会忽略。
 */
export interface QuizShowIf {
  field: string
  codes?: string[] | null
  notCodes?: string[] | null
}

/**
 * 题型参数。
 * - NUMBER：min / max / unit
 * - MATRIX：followUp（某行选「看情况」时的追问题干）+ followUpOptions（追问的固定选项，不让用户打字）
 * - MULTI：maxPick（最多选几个，空 = 不限）、exclusive（互斥选项编码：选了它就不能再选别的）、
 *   dynamic = 'JOB_TAGS' 表示选项里的工种由后端按「当前有在招岗位的工种」生成（求职者题库接口已拼好，前端照 options 渲染即可）
 * - 任意题型：showIf（追问小题的出现条件）
 */
export interface QuizQuestionConfig {
  min?: number | null
  max?: number | null
  unit?: string | null
  followUp?: string | null
  followUpOptions?: { code: string; label: string }[] | null
  maxPick?: number | null
  exclusive?: string[] | null
  showIf?: QuizShowIf | null
  dynamic?: 'JOB_TAGS' | null
  /** 数字题的填法：BIRTH_YM = 让用户选出生年月，页面换算成年龄再提交（D-79）；空 = 直接填数字 */
  input?: 'BIRTH_YM' | null
}

/**
 * 题库里的一行小题。题库 v3（D-65）一共 7 道大题、12 行小题：同一个 groupNo 的几行放在同一页；
 * 页码 / 进度按 groupNo 算（「第 3 / 7 题」），答案按行的 seq 提交。
 */
export interface QuizQuestion {
  /** 行号（答案里的 seq） */
  seq: number
  /** 大题号 1–7；旧题库等于 seq。保存草稿时可不传（按 seq） */
  groupNo?: number | null
  questionType: QuizQuestionType
  stem: string
  hint?: string
  /**
   * 画像字段。题库 v3：job_history 做过的工种 / job_reject 绝对不做的工种 / last_salary 上一份到手 / salary_floor 最低到手 /
   * current_area 现居区域 / commute 通勤 / commute_cond 通勤追问 / relocate 外派范围 / age 年龄 /
   * work_conditions 六项条件 / living_plan 居住 / available_time 到岗。中文名见字典 QuizProfileField。
   */
  profileField: string
  /** HARD_FILTER 硬过滤 / SOFT_WEIGHT 软打分 */
  matchRole: 'HARD_FILTER' | 'SOFT_WEIGHT'
  /** 单选 / 多选题的选项；矩阵题的行；数字题、区域题为空数组 */
  options: QuizOption[]
  config?: QuizQuestionConfig | null
}

export interface QuizView {
  versionId: number
  name: string
  status: 'DRAFT' | 'ACTIVE' | 'ARCHIVED'
  publishedAt?: string
  questions: QuizQuestion[]
}

/** 区域题的答案：省、市、区县必填，镇街选填（≤ 30 字） */
export interface QuizAreaAnswer {
  province: string
  city: string
  district: string
  town?: string | null
}

/**
 * 一行小题的答案，按题型填对应字段。没出现的追问小题（showIf 不满足）不要提交。
 * 校验失败返回 SYS_4000，message 是可以直接给用户看的中文（如「还有 2 道题没答完（第 2、6 题）」「第 1 题最多选 3 个」）。
 */
export interface QuizAnswer {
  seq: number
  /** 单选题的选项编码 */
  code?: string
  /** 多选题选中的选项编码 */
  codes?: string[]
  /** 区域题 */
  area?: QuizAreaAnswer
  /** 旧题库地域锁定题选「是」时的城市（v3 不用） */
  region?: string
  /** 数字题 */
  number?: number
  /** 矩阵题：行编码 → 接受 / 不接受 / 看情况（每行都要选） */
  matrix?: Record<string, MatrixChoice>
  /** 矩阵题选「看情况」的行 → 追问选项编码（followUpOptions 里的 code；不传按 UNCLEAR「说不清」） */
  notes?: Record<string, string>
}

/** 求职者看到的三档匹配度（不展示数字）：较高 / 中等 / 一般。中文名见字典 MatchLevel */
export type MatchLevel = 'HIGH' | 'MEDIUM' | 'LOW'

/** 岗位事实标签（只描述事实，不带金额）；取值的中文名都在字典里 */
export interface JobFacts {
  shiftType?: ShiftType
  standType?: StandType
  physicalLevel?: PhysicalLevel
  overtimeReq?: OvertimeReq
  dormType?: DormType
  mealType?: MealType
  payFrequency?: PayFrequency
  newbieFriendly?: boolean
  trainingProvided?: boolean
}

export interface MatchResultCard {
  rank: number
  jobId: string
  title: string
  companyName?: string
  city?: string
  district?: string
  address?: string
  /** 三档匹配度。D-65：求职者接口不再返回数字匹配分（原 matchScore 字段已删除） */
  matchLevel: MatchLevel
  /** 月综合到手工资区间（岗位自己填的事实） */
  salaryMin: number
  salaryMax: number
  /** 岗位事实标签（班次从这里取，原顶层 shiftType 已移入） */
  facts: JobFacts
  dormProvided: boolean
  dormRoomSize?: number
  dormAircon?: boolean
  mealProvided: boolean
  quotaRemaining: number
  /** 为什么推荐：一段完整的话，原样展示 */
  reason: string
  /** 风险提示：至少 1 句、最多 4 句，原样展示 */
  risks: string[]
  /** 这条结果涉及的默认策略说明（可能为空数组） */
  defaultNotes: string[]
}

/** D-72 「这个不合适」的原因 */
export type MatchDismissReason = 'SALARY_LOW' | 'TOO_FAR' | 'JOB_TYPE' | 'SHIFT' | 'PHYSICAL' | 'DORM' | 'ARRIVAL' | 'OTHER'

export interface MatchOutcome {
  sessionId: string
  scope: MatchScope
  /** false = 没有达到展示线的岗位（results 为空，不展示虚假推荐）：私域已转人才经纪人；公域提示调整条件重新匹配 */
  matched: boolean
  /** 最多 3 个，同一项目最多 2 个 */
  results: MatchResultCard[]
  engineVersion: number
  quizVersion: number
  /** 本次匹配用到的默认策略说明（如「先按新手友好岗位推荐，后续可根据报名反馈调整。」），结果页统一展示一次；结果为空时也可能有 */
  defaultNotes: string[]
  /** 这次结果里本人点了「不合适」的岗位数（D-72）；这些岗位不在 results 里 */
  dismissed?: number
  /** 没匹配到时：先放宽哪道题最有用（画像字段名，如 commute / salary_floor）；说不出来或匹配到了为空（D-79） */
  relaxField?: string | null
}

/** 游客预览卡片：不含岗位编号、公司名称、地址（D-62 先答题后登录） */
export interface MatchPreviewCard {
  rank: number
  title: string
  salaryMin: number
  salaryMax: number
  city?: string
  district?: string
  matchLevel: MatchLevel
  facts: JobFacts
  mealProvided: boolean
  dormProvided: boolean
  reason: string
  risks: string[]
  defaultNotes: string[]
  /** 如「昆山一家劳务公司」 */
  companyHint: string
}

export interface MatchPreviewOutcome {
  matched: boolean
  /** 按渠道码所属公司的岗位预览（否则全平台） */
  privateScope: boolean
  results: MatchPreviewCard[]
  quizVersion: number
  /** 本次匹配用到的默认策略说明（同 MatchOutcome.defaultNotes） */
  defaultNotes: string[]
  /** 没匹配到时：先放宽哪道题最有用（同 MatchOutcome.relaxField） */
  relaxField?: string | null
}

export interface SeekerJobDetail {
  jobId: string
  title: string
  companyName?: string
  projectName?: string
  city?: string
  address?: string
  /** 主工种 */
  jobType: JobType
  /** 工种标签 */
  jobTags: JobType[]
  shiftType: ShiftType
  /** 月综合到手工资区间 */
  salaryMin: number
  salaryMax: number
  /** 薪资结构：只说明由哪几部分组成，不含金额 */
  salaryStructure: SalaryPart[]
  /** 岗位事实标签：只展示事实，不要自己拼「包吃住」之类的承诺性说法 */
  facts: JobFacts
  latestArrival?: LatestArrival
  dormProvided: boolean
  dormRoomSize?: number
  dormAircon?: boolean
  dormPrivateBath?: boolean
  mealProvided: boolean
  minWorkYears: number
  ageMin: number
  ageMax: number
  duties: string
  benefits?: string
  requiredDocuments?: string[]
  notes?: string
  interviewAddress: string
  interviewTimeDesc?: string
  quotaRemaining: number
  lng?: number
  lat?: number
  /** 报名按钮是否可用（实名 / 告知书在点报名后按错误码引导） */
  canApply: boolean
  cannotApplyReason?: string
}

export interface Disclaimer {
  version: string
  title: string
  paragraphs: string[]
  agreed: boolean
}

export interface KycView {
  kycStatus: 'NONE' | 'VERIFIED' | 'REVIEWING' | 'REJECTED'
  realNameMasked?: string
  idCardMasked?: string
  age?: number
  canApply: boolean
}

export interface ApplyResult {
  applicationId: string
  jobTitle: string
  companyName?: string
  interviewAddress?: string
  /** 24h 响应窗口截止（驻场需在此前联系） */
  responseDeadline?: string
}

export interface InterviewNoticeView {
  interviewAt: string
  address: string
  routeTips?: string
  documents?: string[]
  contactName?: string
  contactPhone?: string
  pushedAt: string
}

export interface MyApplication {
  applicationId: string
  jobId: string
  jobTitle?: string
  companyName?: string
  projectName?: string
  city?: string
  address?: string
  status: ApplicationStatus
  createdAt: string
  endedAt?: string
  endReason?: string
  /** 驻场推送的面试信息（C-408） */
  notice?: InterviewNoticeView
  /** 进行中的报名：驻场处理的截止时间（超时会被释放，要让本人看见倒计时） */
  responseDeadline?: string | null
}

export interface InboxItem {
  id: number
  templateCode: string
  title: string
  content: string
  /** 应用内跳转路径 */
  link?: string
  /** 2 = 最高（工伤异常） */
  priority: number
  read: boolean
  createdAt: string
}

/** 驻场 / 项目经理看到的报名（phone 仅驻场返回） */
/** 预支抵扣对账（T-505） */
export interface AdvanceRecon {
  month: string
  months: string[]
  summary: {
    deductTotal: number
    deductCount: number
    payoutTotal: number
    payoutCount: number
    outstandingTotal: number
    outstandingCount: number
    outstandingLeftCount: number
  }
  deductions: {
    payslipId: string
    userId: string
    seekerName: string
    employeeNo?: string
    projectName?: string
    endDate?: string
    grossPay: number
    netPay: number
    advanceDeduct: number
    debtAfter?: number | null
  }[]
  outstanding: {
    userId: string
    seekerName: string
    employeeNo?: string
    projectName?: string
    endDate?: string
    debt: number
    lastChangeAt: string
  }[]
}

export type IncidentSeverity = 'MINOR' | 'SERIOUS' | 'CRITICAL'
export type IncidentStatus = 'OPEN' | 'CLOSED'

/** 工伤紧急异常（T-405） */
export interface IncidentRow {
  id: number
  projectId: string
  projectName: string
  personName: string
  severity: IncidentSeverity
  occurredAt: string
  detail: string
  status: IncidentStatus
  handleNote?: string
  createdAt: string
  closedAt?: string
  reportedByName?: string
  closedByName?: string
}

/** 求职者画像（M-04）：只含本公司的岗位与报名 */
export interface ApplicationInsight {
  /**
   * 画像标签（D-65，每条一句，原样展示）：做过 / 绝对不做的工种、上一份到手档位、最低工资要求是否不确定（不给金额）、
   * 现居区域、通勤接受度、六项条件接受度、居住安排、到岗时间。不含年龄。旧会话按旧口径输出。
   */
  profileTags: string[]
  matchRecords: {
    matchedAt: string
    /** 本次报名来自这次匹配 */
    source: boolean
    jobs: { jobId: string; title: string; matchScore: number; reasonText?: string; appliedJob: boolean }[]
  }[]
  history: {
    applicationId: string
    jobId: string
    jobTitle: string
    status: string
    createdAt: string
    interviewResult?: string
    endedAt?: string
    endReason?: string
  }[]
}

export interface SiteApplication {
  applicationId: string
  userId: string
  /** 脱敏姓名，未实名显示「未实名」 */
  seekerName: string
  phone?: string
  jobId: string
  jobTitle?: string
  projectId: string
  projectName?: string
  status: ApplicationStatus
  /** 报名前是公域用户 */
  fromPublic: boolean
  createdAt: string
  acknowledgedAt?: string
  interviewAt?: string
  /** 24h 响应截止 */
  responseDeadline?: string
  /** ACKNOWLEDGE 首次知悉 / REPUSH 重新推送 */
  allowedActions: string[]
  arrivedAt?: string
  /** 最近一次推送的面试信息（重新推送时预填） */
  notice?: InterviewNoticeView
  /** 待确权 / 已入职时的最近一份劳动合同；signUrl 仅待签署且驻场 / 项目经理可见 */
  contract?: ContractBrief
}

export interface ContractBrief {
  contractId: string
  contractNo: string
  status: string
  signUrl?: string
  createdAt: string
  signedAt?: string
}

export type SiteApplicationSort = 'CREATED_ASC' | 'CREATED_DESC' | 'DEADLINE'

export interface SiteWorkbench {
  /** 待知悉（新报名） */
  pendingAck: number
  pendingInterview: number
  pendingConfirm: number
  /** 4 小时内即将超时的 24h 窗口 */
  windowsDueIn4h: number
  /** 私域待匹配人数 */
  privatePending: number
  /** 今日到厂、仍待录入面试结果 */
  arrivedToday: number
}

export interface AcknowledgeRequest {
  /** ISO 本地时间，如 2026-11-08T09:00:00 */
  interviewAt: string
  address: string
  routeTips?: string
  documents?: string[]
  contactName?: string
  contactPhone?: string
}

/** 批量知悉：同一份面试信息推送给多名求职者（1–50 个报名） */
export interface BatchAcknowledgeRequest extends AcknowledgeRequest {
  applicationIds: string[]
}

/** 批量操作里一个报名的结果：失败时 message 是原因 */
export interface ApplicationBatchItem {
  applicationId: string
  ok: boolean
  message?: string
}

/** 批量初审通过预支的结果（D-71）：有异常提醒的不会被批量通过，逐笔说明原因 */
export interface AdvanceBatchResult {
  succeeded: number
  failed: number
  items: { advanceId: string; ok: boolean; message?: string | null }[]
}

/** 批量知悉 / 批量到厂确认 / 批量面试通过的结果：逐个报名执行，单个失败不影响其他 */
export interface ApplicationBatchResult {
  succeeded: number
  failed: number
  items: ApplicationBatchItem[]
}

export interface MatchSnapshot {
  session: {
    sessionId: string
    userId: string
    quizVersionId: number
    engineVersionId: number
    scope: string
    scopeCompanyId?: string
    answers: string
    profile: string
    status: 'MATCHED' | 'NO_MATCH'
    startedAt: string
    /** 没匹配到时的原因诊断（JSON 字符串，D-79）：cause / relaxField / candidates / supplyOk / passed / filtered / relaxed */
    diagnosis?: string | null
  }
  results: {
    rankNo: number
    jobId: string
    matchScore: number
    jobWeight: number
    sortScore: number
    factorScores: string
    reasonText?: string
    displayed: boolean
  }[]
}

// ------------------------------------------------------------------ Sprint 3：入职闭环

export type ContractStatus = 'PENDING_SIGN' | 'EFFECTIVE' | 'EXPIRED' | 'DISSOLVED' | 'TERMINATED' | 'VOIDED'

/** 后台报名操作（allowedActions）：待面试 ACKNOWLEDGE/REPUSH、ARRIVE、PASS、FAIL、NO_SHOW（仅驻场）、CANCEL；待确权 CONFIRM 或 RESEND_CONTRACT、CANCEL */
export type SiteApplicationAction = 'ACKNOWLEDGE' | 'REPUSH' | 'ARRIVE' | 'PASS' | 'FAIL' | 'NO_SHOW' | 'CANCEL' | 'CONFIRM' | 'RESEND_CONTRACT'

export interface LaborContractView {
  contractId: string
  contractNo: string
  title: string
  companyName?: string
  jobTitle?: string
  projectName?: string
  termStart: string
  termEnd?: string
  status: ContractStatus
  /** 仅待签署时返回 */
  signUrl?: string
  signedAt?: string
  createdAt: string
}

export interface ConfirmOnboardRequest {
  /** 入职日期 yyyy-MM-dd，默认今天（近 3 天到未来 30 天） */
  startDate?: string
  employeeNo?: string
  /** 合同截止日，默认入职起 1 年 */
  termEnd?: string
}

export type StaffSource = 'OWN' | 'PLATFORM' | 'TRANSFER'

export interface StaffRow {
  employmentId: string
  userId: string
  /** 驻场看全名，其他角色脱敏 */
  name: string
  /** 仅驻场返回 */
  phone?: string
  projectId: string
  projectName?: string
  jobId?: string
  jobTitle?: string
  employeeNo?: string
  startDate: string
  endDate?: string
  /** 在岗天数（含入职当天） */
  dutyDays: number
  absenceDaysThisMonth: number
  /** 来源归属：本公司 / 平台自主 / 流转自其他公司（产生流转费） */
  source: StaffSource
  sourceCompanyName?: string
}

/** 批量标记结果：marked 标上的人天数，overwritten 其中覆盖了原有标记的，skipped 没标上的及原因 */
export interface AbsenceBatchResult {
  marked: number
  overwritten: number
  skipped: { employmentId: string; date: string; reason: string }[]
}

/** 每周在岗确认（D-67）：一周的在岗情况与确认状态 */
export interface DutyWeek {
  weekStart: string
  weekEnd: string
  /** 是不是本周（否则是上周） */
  current: boolean
  headcount: number
  absenceDays: number
  /** 这一周所有有人在职的项目都确认过了 */
  confirmed: boolean
  projects: { projectId: string; projectName: string; headcount: number; confirmedAt?: string | null; confirmedByName?: string | null }[]
  /** 这一周标了请假 / 旷工的人 */
  exceptions: { employmentId: string; name: string; employeeNo?: string | null; projectName: string; days: { date: string; type: 'LEAVE' | 'ABSENT' }[] }[]
}

/** 日结发放名单里的一个人（D-68） */
export interface DailyPayRow {
  employmentId: string
  name: string
  employeeNo?: string | null
  projectId: string
  projectName: string
  jobTitle?: string | null
  /** 岗位的发薪方式是日结 */
  dailyJob: boolean
  startDate: string
  endDate?: string | null
  /** 这一天的状态 */
  state: 'ON_DUTY' | 'LEAVE' | 'ABSENT'
  /** 有值 = 这天不能登记，原因 */
  blockReason?: string | null
  /** 要留意的异常：已离职、已申请离职、本月请假旷工多 */
  warnings: string[]
  absenceDaysThisMonth: number
  /** 这天已经登记过的那一笔 */
  payId?: string | null
  paidAmount?: number | null
  paidByName?: string | null
  paidAt?: string | null
  canVoid: boolean
}

export interface DailyPayRoster {
  date: string
  /** 最早能补登记到哪天 */
  minDate: string
  /** 单人单日金额上限（元） */
  maxAmount: number
  rows: DailyPayRow[]
}

export interface DailyPayBatchResult {
  paid: number
  total: number
  skipped: { employmentId: string; reason: string }[]
}

/** 日结台账里的一笔（电脑端后台） */
export interface DailyPayRecord {
  payId: string
  workDate: string
  employmentId: string
  name: string
  employeeNo?: string | null
  projectId: string
  projectName: string
  jobTitle?: string | null
  amount: number
  remark?: string | null
  status: 'PAID' | 'VOIDED'
  createdByName?: string | null
  createdAt: string
  voidedByName?: string | null
  voidedAt?: string | null
  voidReason?: string | null
  canVoid: boolean
}

/** 求职者看到的日结记录 */
export interface MyDailyPay {
  payId: string
  workDate: string
  amount: number
  companyName: string
  projectName: string
  status: 'PAID' | 'VOIDED'
  createdAt: string
}

export interface DutyAbsenceView {
  id: number
  employmentId: string
  absenceDate: string
  absenceType: 'LEAVE' | 'ABSENT'
  markedBy: string
  remark?: string
  createdAt: string
}

export interface MyWork {
  employmentId: string
  companyName?: string
  projectName?: string
  city?: string
  address?: string
  jobTitle?: string
  startDate: string
  /** 有值 = 已离职 */
  endDate?: string
  dutyDays: number
  employeeNo?: string
}

// ---- 求职者自助申请（C 端）：申请取消报名 / 申请离职

/** 我的取消报名申请：驻场同意后报名才取消；报名因其他原因先结束时变为 CLOSED */
export interface CancelRequestMine {
  id: number
  applicationId: string
  reason: string
  status: 'PENDING' | 'APPROVED' | 'REJECTED' | 'CLOSED'
  /** 驻场不同意时的说明 */
  reply?: string
  createdAt: string
  handledAt?: string
}

/** 我的离职申请（当前这份工作最近一条）。SCHEDULED = 已通过、到 resignDate 生效；WITHDRAWN = 本人撤回 */
export interface MyResign {
  id: number
  resignDate: string
  reason: string
  status: 'PENDING' | 'SCHEDULED' | 'APPROVED' | 'REJECTED' | 'WITHDRAWN'
  /** SEEKER = 本人申请；STAFF = 驻场代为发起 */
  source: 'SEEKER' | 'STAFF'
  createdAt: string
  decidedAt?: string
}

// ------------------------------------------------------------------ Sprint 4：流转、离职、花名册、计费

export interface BrokerCaseRow {
  id: number
  userId: string
  seekerName: string
  phoneMasked?: string
  /** LOW_MATCH 匹配度不足 / REMATCH_LIMIT 多次匹配未报名 / SITE_TRANSFER 驻场流转 */
  triggerType: 'LOW_MATCH' | 'REMATCH_LIMIT' | 'SITE_TRANSFER' | 'JOB_CHANGE'
  status: 'OPEN' | 'CONTACTED' | 'RECOMMENDED' | 'APPLIED' | 'RELEASED' | 'CLOSED'
  fromMemberId?: string
  /** 2 小时联系时限 */
  contactDueAt: string
  /** 24 小时出结果时限，超时自动释放 */
  resolveDueAt: string
  contactedAt?: string
  createdAt: string
  matchCount: number
  profileSummary: string
  /** CONTACT / REPORT / RECOMMEND / RELEASE */
  allowedActions: string[]
  fromMemberName?: string
  brokerName?: string
}

export interface BrokerReport {
  id: number
  caseId: number
  /** 画像摘要（D-65 口径同 ApplicationInsight.profileTags，用「；」连接）+ 入池原因；不含工资底线金额和年龄 */
  summary: string
  /** 企业侧保留数字匹配分（平台内部参考，不要展示给求职者） */
  recommendations: { jobId: string; title: string; matchScore: number; reason: string }[]
  generator: 'TEMPLATE' | 'LLM'
  createdAt: string
}

export interface MyRecommendation {
  id: number
  jobId: string
  jobTitle?: string
  companyName?: string
  note?: string
  decision: 'PENDING' | 'ACCEPTED' | 'DECLINED'
  createdAt: string
}

export interface ResignRow {
  id: number
  employmentId: string
  userId: string
  name: string
  projectId: string
  resignDate: string
  reason?: string
  /** SCHEDULED = 已审核通过、离职日未到，到期自动生效（D-59）；WITHDRAWN = 员工本人撤回 */
  status: 'PENDING' | 'SCHEDULED' | 'APPROVED' | 'REJECTED' | 'WITHDRAWN'
  requestedBy: string
  approvedBy?: string
  createdAt: string
  projectName?: string
  jobTitle?: string
  employeeNo?: string
  requestedByName?: string
  approvedByName?: string
  /** 谁发起的：SEEKER = 员工本人在求职者端申请（requestedByName 为空，显示「本人申请」），STAFF = 驻场 / 项目经理发起 */
  source?: 'SEEKER' | 'STAFF'
}

/** 求职者提交的「申请取消报名」（驻场 / 项目经理处理）：PENDING 待处理、APPROVED 已同意并取消、REJECTED 未同意、CLOSED 报名已因其他原因结束 */
export type CancelRequestStatus = 'PENDING' | 'APPROVED' | 'REJECTED' | 'CLOSED'

export interface CancelRequestRow {
  id: number
  applicationId: string
  userId: string
  /** 已脱敏 */
  seekerName: string
  jobTitle?: string
  projectId: string
  projectName?: string
  applicationStatus: ApplicationStatus
  reason: string
  status: CancelRequestStatus
  reply?: string
  handledByName?: string
  createdAt: string
  handledAt?: string
}

export interface RosterRowResult {
  rowNo: number
  success: boolean
  error?: string
  userId?: string
}

export interface RosterBatchResult {
  batchId: string
  total: number
  success: number
  failed: number
  /** 导入时在免费期内 → 计入存量 */
  inFreePeriod: boolean
  rows: RosterRowResult[]
}

export interface RosterBatch {
  batchId: string
  totalRows: number
  successRows: number
  failedRows: number
  inFreePeriod: boolean
  status: string
  operatorId: string
  createdAt: string
}

export type BillStatus = 'GENERATED' | 'ISSUED' | 'DISPUTED' | 'CONFIRMED' | 'SETTLED'

export interface MonthlyBill {
  billId: string
  companyId: string
  /** YYYY-MM */
  billMonth: string
  /** 增长技术服务费 */
  serviceFee: number
  /** 作为接收方应付的流转费 */
  transferPayable: number
  /** 作为来源方应收（不与应付轧差） */
  transferReceivable: number
  /** 应付合计 = 服务费 + 应付流转费 */
  payable: number
  status: BillStatus
  issuedAt?: string
  disputeDeadline?: string
  settleDeadline?: string
  settledAt?: string
  /** 逾期天数：未结清（已下发 / 已确认）且过了结算截止日才大于 0，其余为 0 */
  overdueDays: number
  /** 最近一笔付款凭证的状态；没提交过为 null */
  paymentStatus: BillPaymentStatus | null
  /** 平台付流转分成（应收流转费）的日期 yyyy-MM-dd；还没付为 null */
  receivablePaidDate: string | null
}

export type BillPaymentStatus = 'PENDING' | 'CONFIRMED' | 'REJECTED'

/** 付款凭证：老板线下转账后提交，平台核对到账后确认（账单结清）或退回 */
export interface BillPayment {
  id: number
  billId: string
  companyId: string
  amount: number
  /** yyyy-MM-dd */
  paidDate: string
  payerName: string
  bankRef?: string
  /** 凭证文件 key，查看用 fetchFileUrl */
  voucherKey: string
  remark?: string
  status: BillPaymentStatus
  submittedBy: string
  createdAt: string
  reviewedBy?: string
  reviewedAt?: string
  /** 确认备注 / 退回原因 */
  reviewRemark?: string
}

export interface BillPaymentRequest {
  amount: number
  paidDate: string
  payerName: string
  bankRef?: string
  voucherKey: string
  remark?: string
}

/** 平台收款账户（系统参数维护）；平台没填时各项是以「（请」开头的占位文字 */
export interface BillPayee {
  name: string
  bank: string
  account: string
}

/** 公司收款账户（老板登记）：平台把流转分成（应收流转费）付到这个账户 */
export interface CompanyPayee {
  accountName: string
  bankName: string
  /** 完整账号 */
  accountNo: string
  /** 账号后 4 位 */
  accountTail: string
  updatedAt: string
}

/** 户名、开户行 2–100 字；账号 8–30 位数字（空格、短横线后端会去掉） */
export interface CompanyPayeeRequest {
  accountName: string
  bankName: string
  accountNo: string
}

/** 流转分成付款记录：平台线下转账后登记，一张账单一次付清应收流转费 */
export interface ReceivablePayout {
  id: number
  billId: string
  companyId: string
  amount: number
  /** yyyy-MM-dd */
  paidDate: string
  bankRef?: string
  /** 付款回单文件 key（选填），查看用 fetchFileUrl */
  voucherKey?: string
  remark?: string
  /** 付款时的收款账户快照 */
  accountName: string
  bankName: string
  accountTail: string
  paidBy: string
  createdAt: string
}

/** 金额固定为账单的应收流转费，不用传 */
export interface ReceivablePayoutRequest {
  paidDate: string
  bankRef?: string
  voucherKey?: string
  remark?: string
}

/** 待付流转分成汇总 */
export interface ReceivablesSummary {
  unpaidBills: number
  unpaidAmount: number
  /** 其中还没登记收款账户的公司数 */
  withoutPayee: number
}

/** 对账管理汇总条 */
export interface BillsSummary {
  paymentPending: number
  overdueBills: number
  overdueAmount: number
}

/** 账单列表筛选：有凭证待确认 / 逾期未结清 / 流转分成待付（已下发、应收大于 0、还没登记付款） */
export type BillFlag = 'PAYMENT_PENDING' | 'OVERDUE' | 'RECEIVABLE_UNPAID'

export interface BillDayLine {
  bizDate: string
  inFreePeriod: boolean
  employedCount: number
  stockBase: number
  incrementCount: number
  serviceFee: number
  transferPayable: number
  transferReceivable: number
}

export interface BillDispute {
  id: number
  billId: string
  content: string
  status: 'OPEN' | 'ACCEPTED' | 'REJECTED'
  raisedBy: string
  reply?: string
  createdAt: string
  repliedAt?: string
}

export interface BillDetail {
  bill: MonthlyBill
  days: BillDayLine[]
  disputes: BillDispute[]
  /** 付款凭证，新的在前 */
  payments: BillPayment[]
  /** 流转分成付款记录；平台还没付为 null */
  receivablePayout: ReceivablePayout | null
}

/** 企业端账单详情：多带平台收款账户 */
export interface TenantBillDetail extends BillDetail {
  payee: BillPayee
}

/** 中台账单详情：多带公司登记的收款账户（完整账号，转账用）；没登记为 null */
export interface OpsBillDetail extends BillDetail {
  companyPayee: CompanyPayee | null
}

export interface LedgerLine {
  /** PAYABLE 流入（我付）/ RECEIVABLE 流出（我收） */
  direction: 'PAYABLE' | 'RECEIVABLE'
  userId: string
  counterpartCompanyId?: string
  days: number
  amount: number
  /** 流入应付：来源公司简称（来源为平台时为「平台」）；流出应收不暴露去向公司 */
  counterpartCompanyName?: string
}

export interface DailyBillingResult {
  bizDate: string
  ruleVersion: number
  companies: number
  transferLines: number
  serviceFee: number
  transferFee: number
}

export interface BillingRuleRow {
  version: number
  effectiveFrom: string
  serviceUnitPrice: number
  transferUnitPrice: number
  supplyShare: number
  freeMonths: number
  createdBy?: string
  createdAt: string
}

export interface CompanyCloseResult {
  unboundUsers: number
  offlineJobs: number
  disabledMembers: number
}

// ------------------------------------------------------------------ Sprint 5：预支、工资、风控

export interface AdvanceQuota {
  /** 5 项准入全部满足 */
  eligible: boolean
  /** 不满足的原因（直接展示） */
  reasons: string[]
  /** 有效在岗日（扣除请假旷工） */
  dutyDays: number
  /** 当前 7 天周期内已累计天数（进度条 x/7） */
  progressInCycle: number
  daysPerChance: number
  grantedThisMonth: number
  usedThisMonth: number
  remainingThisMonth: number
  monthlyLimit: number
  /** 单次固定金额 */
  amount: number
  debt: number
}

export type AdvanceStatus = 'SUBMITTED' | 'SITE_APPROVED' | 'PM_APPROVED' | 'PAID' | 'PARTIALLY_REPAID' | 'REPAID' | 'REJECTED'

export interface AdvanceRow {
  advanceId: string
  userId: string
  /** 公司后台返回脱敏姓名 */
  seekerName?: string
  projectId: string
  amount: number
  bizMonth: string
  status: AdvanceStatus
  repaidAmount: number
  paidAt?: string
  createdAt: string
  /** SITE_APPROVE / SITE_REJECT / PM_APPROVE / PM_REJECT / PAYOUT */
  allowedActions: string[]
  projectName?: string  /** 公司侧还没拨款的记录才有：申请人在本公司的在岗情况，给审批人核对 */
  check?: AdvanceCheck | null
}

/** 预支审批人要看的在岗情况；blocking 为 true 时后端不让通过 / 拨款 */
export interface AdvanceCheck {
  onDuty: boolean
  startDate?: string | null
  dutyDays: number
  leaveThisMonth: number
  absentThisMonth: number
  lastAbsentDate?: string | null
  /** PENDING 离职待审 / SCHEDULED 离职待生效 */
  resignStatus?: string | null
  resignDate?: string | null
  debt?: number | null
  warnings: string[]
  blocking: boolean
}

export interface DebtLogEntry {
  changeType: 'PAYOUT' | 'DEDUCT' | 'WRITE_OFF'
  amount: number
  balanceAfter: number
  advanceId?: string
  payslipId?: string
  createdAt: string
}

export interface Payslip {
  payslipId: string
  payMonth: string
  companyName?: string
  grossPay: number
  socialInsurance: number
  incomeTax: number
  otherDeduct: number
  /** 预支抵扣 */
  advanceDeduct: number
  netPay: number
}

export interface PayrollRowResult {
  rowNo: number
  success: boolean
  error?: string
  payslipId?: string
  advanceDeduct?: number
  netPay?: number
  /** 回显表格里的手机号（脱敏）与工号，便于定位失败行 */
  phoneMasked?: string
  employeeNo?: string
}

export interface PayrollBatchResult {
  /** 全部失败时不建批次，为 null */
  batchId: string | null
  payMonth: string
  headcount: number
  grossTotal: number
  advanceDeductTotal: number
  netTotal: number
  rows: PayrollRowResult[]
}

export type ComplaintCategory = 'FULL_STILL_HIRING' | 'INFO_FALSE' | 'MISMATCH_AFTER_INTERVIEW'

// ---------------------------------------------------------------- 看板与报表（Sprint 5）
export interface PmBoard {
  pendingInterview: number
  pendingConfirm: number
  employed: number
  resignedThisMonth: number
  arrivedToday: number
  hiredThisMonth: number
  recruitingJobs: number
}

export interface OwnerProjectRow {
  projectId: string
  name: string
  city: string | null
  managers: string | null
  employed: number
  hiredThisMonth: number
  resignedThisMonth: number
}

export interface OwnerOverview {
  totalHired: number
  employed: number
  hiredThisMonth: number
  resignedThisMonth: number
  privatePool: number
  transferIn: number
  transferOut: number
  projects: OwnerProjectRow[]
}

export interface ChannelFunnelRow {
  code: string
  name: string
  memberId: string | null
  projectId: string | null
  visits: number
  registrations: number
  applied: number
  hired: number
}

export interface OpsOverview {
  companies: number
  pendingCompanies: number
  employed: number
  hiredToday: number
  registeredToday: number
  applicationsToday: number
  publicSeekers: number
  recruitingJobs: number
  yesterday: {
    date: string
    serviceFee: number
    transferFee: number
    transferCount: number
    platformTake: number
    /** 与来源公司分成后平台拿到的部分（D-19） */
    transferCommission: number
    /** 来源为平台 / 来源公司已注销，流转费全归平台（D-19） */
    transferFullIncome: number
  }
  monthServiceFee: number
  monthTransferCommission: number
  monthTransferFullIncome: number
  trend: { d: string; registrations: number }[]
}

// ---------------------------------------------------------------- 岗位知识库（T-305 / C-409）
export interface KbEntry {
  id: number
  projectId: string | null
  projectName: string | null
  jobId: string | null
  jobTitle: string | null
  question: string
  answer: string
  updatedBy: string
  updatedAt: string
}

export interface KbPending {
  id: number
  jobId: string
  jobTitle: string
  projectId: string
  question: string
  askedTimes: number
  lastAskedAt: string
}

export interface KbAskResult {
  answered: boolean
  question: string
  answer: string
  matchedQuestion: string | null
}

export interface AdvanceApprovalStep {
  step: 'SITE' | 'PM' | 'PAYOUT'
  decision: 'APPROVE' | 'REJECT'
  opinion?: string
  at: string
}

/** 单笔预支：ledger 为本笔的拨款与分摊抵扣，balanceAfter = 本笔剩余未还 */
export interface AdvanceDetail {
  advance: AdvanceRow
  approvals: AdvanceApprovalStep[]
  ledger: DebtLogEntry[]
}

// ---------------------------------------------------------------- 平台中台：引擎参数 / 实名风控 / 通知模板（P-13 / P-14 / P-16）
export type VersionStatus = 'DRAFT' | 'ACTIVE' | 'ARCHIVED'

/**
 * config 结构与后端 EngineConfig 一致。D-65 打分规则 v2 起：
 * - factorWeights：{ salary 30, jobType 20, commute 15, conditions 15, living 10, arrival 10 }，六项之和必须 = 100
 *   （旧版本的 distance / shift / dorm / experience 读出来时已换成新名字）
 * - displayThreshold 展示线（60）、resultCount（3）、maxPerProject 同项目最多几个（2）、maxPerCompanyPublic 公域同公司最多几个
 * - levelHigh（85）/ levelMedium（70）：三档匹配度分界
 * - adjust 运营微调：{ maxTotal 5, lowQuotaMax 3, lowQuotaBonus 2, longPostDays 30, longPostBonus 1, highCreditMin 90,
 *   highCreditBonus 1, lowCreditBelow 60, lowCreditPenalty 2, creditBlockBelow 30, noComplaintBonus 1, complaintPenalty 1, complaintBlockAt 3 }
 * - distanceScore / decay / lowConversion / credit / penalty / quota / newJobBoost：岗位权重用，岗位权重不再参与排序，只有 ≤ 0 时不推荐
 */
export interface EngineVersion {
  versionId: number
  status: VersionStatus
  config: Record<string, unknown>
  publishedBy?: string
  publishedAt?: string
  createdAt: string
}

export type KycReviewType = 'ID_OCCUPIED_APPEAL' | 'BLACKLIST_APPEAL' | 'LOW_CONFIDENCE' | 'FRAUD_SUSPECT'
export type ReviewStatus = 'PENDING' | 'APPROVED' | 'REJECTED'

export interface KycOccupant {
  userId: string
  phoneMasked: string
  userStatus: string
  registeredAt: string
  boundCompanyId?: string
  /** 原账号不在报名 / 待确权 / 在岗中，可以解除实名 */
  releasable: boolean
}

/** 刷单嫌疑涉及的账号（D-17）：建单前 24 小时内用同一证件提交过实名 */
export interface FraudAccount {
  userId: string
  phoneMasked: string
  registeredAt: string
  sourceCompanyId?: string
  sourceCompanyName?: string
  channelCode?: string
  attempts: number
  lastAt: string
  /** 证件当前绑定在这个账号上（持有人不计入扣分） */
  holder: boolean
}

/** 答题漏斗（P-12）：最近 N 天，按人去重 */
/** 系统运行状态（运营中台工作台） */
export interface OpsHealth {
  jobs: { name: string; title: string; lastRunAt?: string; minutesAgo?: number; expectedEveryMinutes: number; state: 'OK' | 'LATE' | 'NEVER' }[]
  outbox: { pending: number; stuck: number; dead: number }
  sms: { sentToday: number; failedToday: number; deferredPending: number }
  issues: number
  issueTexts: string[]
}

export interface QuizFunnel {
  days: number
  from: string
  opened: number
  submitted: number
  matched: number
  applied: number
  /** 匹配次数 / 其中用了默认策略的 / 做过一致性校验的（D-74 之后的）/ 其中答案对不上被提示的 */
  sessions?: number
  sessionsDefault?: number
  sessionsChecked?: number
  sessionsInconsistent?: number
  /** 没匹配到岗位的匹配次数，以及各原因分别多少次（D-79；键为 NoMatchCause 字典编码） */
  sessionsNoMatch?: number
  noMatchCauses?: Record<string, number>
  /** 按生效题库逐题：entered 进到过这道题的人数；left 最远只做到这道题、之后也没提交答案的人数 */
  steps?: { seq: number; stem: string; entered: number; left: number }[]
  /** 推荐被求职者说「不合适」的情况（D-72） */
  dismiss?: {
    total: number
    users: number
    byReason: { reason: MatchDismissReason; cnt: number }[]
    topJobs: { jobId: string; title?: string | null; companyName?: string | null; cnt: number; salaryLow: number; tooFar: number; jobType: number; shift: number; other: number }[]
  }
}

/** 实名拦截记录（P-14） */
export interface KycInterception {
  id: number
  userId: string
  result: string
  birthDate?: string
  ip?: string
  createdAt: string
  phoneMasked?: string
  kycStatus: string
  sourceCompanyName?: string
}

/** 本月超时释放与获客损失（T-102） */
export interface TimeoutReleases {
  month: string
  released: number
  ownLeadsLost: number
  releasedLastMonth: number
  byReason: { event: string; cnt: number }[]
}

/** 归属争议（P-08） */
export interface AttributionDispute {
  id: number
  userId: string
  companyId?: string
  companyName?: string
  content: string
  status: 'OPEN' | 'RESOLVED'
  conclusion?: string
  createdAt: string
  resolvedAt?: string
  createdByName?: string
  resolvedByName?: string
}

/** 最近一张人才经纪人工单的进度（C-305） */
export interface BrokerProgress {
  id: number
  status: 'OPEN' | 'CONTACTED' | 'RECOMMENDED' | 'APPLIED' | 'RELEASED' | 'CLOSED'
  triggerType: string
  companyName?: string
  createdAt: string
  contactDueAt: string
  resolveDueAt: string
  contactedAt?: string
  closedAt?: string
  recommendCount: number
  firstRecommendedAt?: string
}

/** 我的台账（C-506） */
export interface LedgerApplication {
  applicationId: string
  jobTitle: string
  companyName: string
  status: string
  createdAt: string
  acknowledgedAt?: string
  interviewAt?: string
  interviewAddress?: string
  arrivedAt?: string
  interviewResult?: 'PASS' | 'FAIL'
  endedAt?: string
  endReason?: string
}
export interface LedgerEmployment {
  employmentId: string
  companyName: string
  projectName?: string
  jobTitle?: string
  startDate: string
  endDate?: string
  endReason?: string
  days: number
}
export interface SeekerLedger {
  applications: LedgerApplication[]
  employments: LedgerEmployment[]
  payslips: Payslip[]
}

/** 我的简历（C-504）：form 可编辑，archive 只读 */
export interface ResumeForm {
  wechatId?: string
  emergencyName?: string
  emergencyPhone?: string
  expectJobTypes: string[]
  expectRegions: string[]
  workYears?: number
  skillTags: string[]
  intro?: string
}
export interface ResumeArchive {
  realName?: string
  gender?: string
  age?: number
  kycStatus: string
  userStatus: string
  registeredAt: string
  current?: LedgerEmployment
  history: LedgerEmployment[]
  leaveDays: number
  absentDays: number
  applicationCount: number
}
export interface SeekerResume {
  form: ResumeForm
  archive: ResumeArchive
}

/** 流转人员台账：逐人的计费起止与金额；流出（RECEIVABLE）不含姓名、岗位、去向公司 */
export interface CirculationPerson {
  direction: 'PAYABLE' | 'RECEIVABLE'
  userId: string
  name?: string
  counterpartCompanyId?: string
  counterpartCompanyName?: string
  jobTitle?: string
  firstDate: string
  lastDate: string
  days: number
  dailyAmount: number
  monthAmount: number
  totalAmount: number
  active: boolean
}

export interface HolidayRow {
  holidayDate: string
  /** true = 调休上班日；false = 放假 */
  isWorkday: boolean
  name: string
}

export interface SysParamRow {
  paramKey: string
  paramValue: string
  valueType: 'INT' | 'DECIMAL' | 'DURATION' | 'TIME' | 'STRING' | 'BOOL'
  description: string
  updatedBy?: string
  updatedByName?: string
  updateRemark?: string
  updatedAt: string
}

export interface KycReviewRow {
  id: number
  userId: string
  reviewType: KycReviewType
  status: ReviewStatus
  /** 申诉人填写的理由 */
  remark: string
  reviewerId?: string
  reviewerRemark?: string
  createdAt: string
  reviewedAt?: string
  userStatus: string
  registeredAt: string
  kycAt?: string
  phoneMasked: string
  occupant?: KycOccupant | null
  accounts?: FraudAccount[]
  blacklist?: { id: number; reasonCode: string; detail?: string; createdAt: string }[]
}

export interface BlacklistRow {
  id: number
  userId: string
  reasonCode: string
  detail?: string
  status: 'ACTIVE' | 'LIFTED'
  createdBy?: string
  createdAt: string
  liftedAt?: string
  phoneMasked?: string
}

export interface MyAppeal {
  id: number
  reviewType: KycReviewType
  status: ReviewStatus
  remark: string
  reviewerRemark?: string
  createdAt: string
  reviewedAt?: string
}

export type NotifyChannel = 'INBOX' | 'SMS'

export interface NotifyTemplateView {
  templateCode: string
  channels: NotifyChannel[]
  title: string
  content: string
  /** 文案可用变量（${name}） */
  variables: string[]
  smsTemplateId?: string
  respectQuietHours: boolean
  enabled: boolean
  updatedBy?: string
  updatedAt: string
}

/** A-03 私域待匹配：phone 驻场为完整号码，其他角色脱敏 */
export interface PrivatePendingRow {
  userId: string
  seekerName: string
  phone: string
  registeredAt: string
  deadline: string
  channelCode?: string
  channelMemberName?: string
  /** 渠道码名称（公司码 / 项目码 / 成员码创建时起的名字） */
  channelName?: string
  /** 已在流转池（不可重复转交） */
  inBrokerPool: boolean
}

export interface PayrollBatch {
  batchId: string
  payMonth: string
  headcount: number
  grossTotal: number
  advanceDeductTotal: number
  netTotal: number
  status: string
  operatorId: string
  createdAt: string
}

export interface PenaltyRow {
  companyId: string
  companyName?: string
  level: number
  reason: string
  startDate: string
  endDate?: string
  createdBy?: string
  createdAt: string
}

export interface CompanyLookup {
  companyId: string
  name: string
  shortName?: string
  companyStatus: string
  creditScore: number
}

// ---------------------------------------------------------------- 问题反馈（C-508）/ 工资申诉（C-702）
export type FeedbackCategory = 'ACCOUNT' | 'JOB' | 'PAY' | 'CONTRACT' | 'SUGGEST' | 'OTHER'
export type FeedbackStatus = 'OPEN' | 'REPLIED' | 'CLOSED'
export interface MyFeedback {
  id: number
  category: FeedbackCategory
  content: string
  status: FeedbackStatus
  reply?: string
  createdAt: string
  handledAt?: string
}
export interface FeedbackRow extends MyFeedback {
  userId: string
  seekerName: string
  phoneMasked?: string
  /** 用户主动留的回访电话 */
  contact?: string
  boundCompanyName?: string
  handledByName?: string
}
export type PayslipAppealItem = 'GROSS' | 'SOCIAL' | 'TAX' | 'OTHER_DEDUCT' | 'ADVANCE_DEDUCT' | 'NET' | 'OTHER'
export type PayslipAppealStatus = 'OPEN' | 'RESOLVED' | 'REJECTED'
export interface MyPayslipAppeal {
  id: number
  payslipId: string
  itemCode?: PayslipAppealItem
  content: string
  status: PayslipAppealStatus
  reply?: string
  createdAt: string
  handledAt?: string
}
export interface PayslipAppealRow extends MyPayslipAppeal {
  seekerName: string
  phoneMasked?: string
  employeeNo?: string
  projectName?: string
  payMonth: string
  grossPay: number
  socialInsurance: number
  incomeTax: number
  otherDeduct: number
  advanceDeduct: number
  netPay: number
  handledByName?: string
}
