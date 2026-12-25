/** Kinds of maimai items that can be granted, in the order the admin picks from. */
export const ITEM_KINDS: { id: number, label: string }[] = [
  { id: 2, label: "称号" }, { id: 3, label: "头像" }, { id: 1, label: "姓名框" }, { id: 11, label: "背景" },
  { id: 10, label: "搭档" }, { id: 9, label: "旅行伙伴" }, { id: 12, label: "Ticket" },
  { id: 5, label: "乐曲解锁" }, { id: 6, label: "MASTER 解锁" }, { id: 7, label: "Re:MASTER 解锁" }, { id: 8, label: "STRONG 解锁" },
]
/** The only kind of which a player can have more than one. */
export const TICKET = 12
export const kindName = (kind: number) => ITEM_KINDS.find(item => item.id === kind)?.label ?? `类型 ${kind}`
