<script lang="ts">
  import Icon from "../components/ui/Icon.svelte";
  import { CARD, GAME, USER } from "../libs/sdk.js";
  import type { CardSummary, MikuNetUser } from "../libs/generalTypes";
  import type { GameName } from "../libs/scoring";
  import StatusOverlays from "../components/StatusOverlays.svelte";
  import { t } from "../libs/i18n";
  import ImportDataAction from "./Home/ImportDataAction.svelte";
  import { FEATURE_FLAGS } from "../libs/features";
  import { ANNUAL_STATUS } from "../libs/annual";
  import DashboardTabs from "../components/DashboardTabs.svelte";
  import Spinner from "../components/ui/Spinner.svelte";
  import { pfp } from "../libs/ui";
  import { toast } from "../libs/toast";
  import * as acUrl from "../libs/acUrl";
  import NameReviewPopup from "../components/NameReviewPopup.svelte";

  USER.ensureLoggedIn();

  let me: MikuNetUser;
  let error = "";
  let gameProfiles: CardSummary | null = null;
  let exportLoading = false;

  const gameLabels: Record<GameName, string> = {
    mai2: "舞萌DX",
    chu3: "中二节奏",
    ongeki: "音击",
    wacca: "WACCA"
  };

  USER.me().then(async (m) => {
    me = m;
    try {
      gameProfiles = await CARD.userGames(m.username);
    } catch (e) {
      error = e instanceof Error ? e.message : String(e);
    }
  }).catch(e => error = e.message)

  if (acUrl.has()) location.href = "/cards"

  $: playedGames = gameProfiles ? (Object.keys(gameLabels) as GameName[]).filter(game => gameProfiles?.[game]) : [];
  $: physicalCards = me ? me.cards.filter(card => !card.isGhost).length : 0;

  // One line under the name: what the player has been up to.
  $: tagline = !gameProfiles ? `@${me?.username ?? ""}`
    : playedGames.length === 0 ? `@${me?.username} · 还没有游戏档案，去机台刷卡开始第一局吧`
    : `@${me?.username}`;

  function greeting() {
    const hour = new Date().getHours();
    return hour < 6 ? "夜深了" : hour < 12 ? "早上好" : hour < 18 ? "下午好" : "晚上好";
  }

  async function exportData() {
    if (!gameProfiles?.mai2 || exportLoading) return;
    exportLoading = true;
    try {
      const exported = await GAME.export("mai2");
      const blob = new Blob([JSON.stringify(exported, null, 2)], { type: "application/json" });
      const url = URL.createObjectURL(blob);
      const anchor = document.createElement("a");
      anchor.href = url;
      anchor.download = `MikuNet_data_${me.username}.json`;
      anchor.click();
      URL.revokeObjectURL(url);
      toast.success("舞萌 DX 存档已开始下载");
    } catch (e) {
      error = e instanceof Error ? e.message : String(e);
    } finally {
      exportLoading = false;
    }
  }
</script>

<main class="page dashboard-page">
  {#if me}
    <header class="dashboard-header">
      <a class="identity" href={`/u/${me.username}`}>
        <img alt="" use:pfp={me} />
        <div>
          <span class="muted">{greeting()}，欢迎回来</span>
          <h1>{me.computedName}</h1>
          <span class="subtle">{tagline}</span>
        </div>
      </a>
      <div class="header-actions">
        <a class="btn" href={`/u/${me.username}`}><Icon icon="solar:user-circle-bold-duotone" />我的档案</a>
        <a class="btn btn-icon" href="/settings" aria-label="账号设置" title="账号设置"><Icon icon="solar:settings-bold-duotone" /></a>
      </div>
    </header>

    <DashboardTabs showSetup={me.canModifyKeychips} />

    {#if !me.emailConfirmed}
      <div class="alert"><Icon icon="solar:letter-opened-bold-duotone" /><p><strong>邮箱还未验证。</strong>请打开注册邮箱中的验证邮件完成验证，验证后即可使用全部功能。</p></div>
    {/if}
    {#if physicalCards === 0}
      <div class="alert alert-info"><Icon icon="solar:card-bold-duotone" /><p>还没有绑定实体卡。<a href="/cards">绑定一张 Aime / FeliCa 卡</a>，即可在机台上刷卡同步成绩。</p></div>
    {/if}

    <NameReviewPopup />

    <section class="stats" aria-label="账号概览">
      <a class="stat" href="/cards">
        <span class="stat-icon tone-teal"><Icon icon="solar:card-bold-duotone" /></span>
        <span class="stat-label">实体卡</span>
        <strong class="num">{physicalCards}<small> 张</small></strong>
        <span class="stat-link">管理卡片<Icon icon="line-md:chevron-small-right" /></span>
      </a>
      <a class="stat" href={`/u/${me.username}`}>
        <span class="stat-icon tone-pink"><Icon icon="solar:gameboy-bold-duotone" /></span>
        <span class="stat-label">游戏档案</span>
        <strong class="num">{#if gameProfiles}{playedGames.length}<small> / 4 款</small>{:else}<span class="skeleton stat-skeleton"></span>{/if}</strong>
        <span class="stat-link">查看成绩<Icon icon="line-md:chevron-small-right" /></span>
      </a>
      <a class="stat" href="/settings">
        <span class="stat-icon tone-gold"><Icon icon="solar:shield-check-bold-duotone" /></span>
        <span class="stat-label">邮箱验证</span>
        <strong class:success={me.emailConfirmed} class:warning={!me.emailConfirmed}>{me.emailConfirmed ? "已完成" : "待验证"}</strong>
        <span class="stat-link">账号设置<Icon icon="line-md:chevron-small-right" /></span>
      </a>
    </section>

    <section class="section">
      <div class="section-header"><div><h2>快捷入口</h2><p>常用功能，一步直达</p></div></div>
      <div class="tile-grid">
        {#if $ANNUAL_STATUS.open && gameProfiles?.mai2}
          <a class="tile" href="/annual"><span class="tile-icon tone-pink"><Icon icon="solar:calendar-mark-bold-duotone" /></span><span class="tile-copy"><strong>{$ANNUAL_STATUS.year} 年度报告</strong><small>回顾你这一年的舞萌故事，生成专属长图</small></span><Icon class="arrow" icon="line-md:chevron-small-right" /></a>
        {/if}
        <a class="tile" href={`/u/${me.username}`}><span class="tile-icon tone-teal"><Icon icon="solar:user-circle-bold-duotone" /></span><span class="tile-copy"><strong>我的档案</strong><small>{gameProfiles ? (playedGames.length ? `${playedGames.map(game => gameLabels[game]).join("、")} · Rating 趋势与 B50` : "刷卡游玩一次后即可生成档案") : "正在读取游戏档案…"}</small></span><Icon class="arrow" icon="line-md:chevron-small-right" /></a>
        <a class="tile" href="/cards"><span class="tile-icon tone-pink"><Icon icon="solar:card-bold-duotone" /></span><span class="tile-copy"><strong>卡片管理</strong><small>绑定 Access Code 或 FeliCa 卡号</small></span><Icon class="arrow" icon="line-md:chevron-small-right" /></a>
        {#if me.canModifyKeychips}
          <a class="tile" href="/setup"><span class="tile-icon tone-gold"><Icon icon="solar:plug-circle-bold-duotone" /></span><span class="tile-copy"><strong>连接设置</strong><small>生成 segatools 配置，管理 Keychip</small></span><Icon class="arrow" icon="line-md:chevron-small-right" /></a>
        {/if}
        <a class="tile" href="/ranking"><span class="tile-icon tone-blue"><Icon icon="solar:ranking-bold-duotone" /></span><span class="tile-copy"><strong>排行榜</strong><small>看看你在服务器里排第几</small></span><Icon class="arrow" icon="line-md:chevron-small-right" /></a>
        {#if gameProfiles?.mai2}
          <a class="tile" href="/friends"><span class="tile-icon tone-teal"><Icon icon="solar:users-group-two-rounded-bold-duotone" /></span><span class="tile-copy"><strong>好友与劲敌</strong><small>添加好友，设置游戏内劲敌</small></span><Icon class="arrow" icon="line-md:chevron-small-right" /></a>
          {#if $FEATURE_FLAGS.claim}<a class="tile" href="/claim"><span class="tile-icon tone-gold"><Icon icon="solar:hand-money-bold-duotone" /></span><span class="tile-copy"><strong>创哥理赔</strong><small>服务异常时，自行补传成绩或修改舞里程</small></span><Icon class="arrow" icon="line-md:chevron-small-right" /></a>{/if}
          {#if $FEATURE_FLAGS.redeem}<a class="tile" href="/redeem"><span class="tile-icon tone-violet"><Icon icon="solar:gift-bold-duotone" /></span><span class="tile-copy"><strong>兑换码</strong><small>输入兑换码，领取收藏品</small></span><Icon class="arrow" icon="line-md:chevron-small-right" /></a>{/if}
          <a class="tile" href="/circle"><span class="tile-icon tone-pink"><Icon icon="solar:users-group-rounded-bold-duotone" /></span><span class="tile-copy"><strong>圈子</strong><small>加入同好圈子，一起累积点数</small></span><Icon class="arrow" icon="line-md:chevron-small-right" /></a>
        {/if}
        <a class="tile" href="/pass"><span class="tile-icon tone-violet"><Icon icon="solar:ticket-bold-duotone" /></span><span class="tile-copy"><strong>Magical Pass</strong><small>{me.isAdmin ? "开通通行证，下载专属 Pass 图" : "查看通行证状态，下载专属 Pass 图"}</small></span><Icon class="arrow" icon="line-md:chevron-small-right" /></a>
      </div>
    </section>

    <section class="section">
      <div class="section-header"><div><h2>存档备份</h2><p>迁移存档或导出备份，换服、换机都不怕丢数据</p></div></div>
      <div class="tile-grid">
        <ImportDataAction />
        <button class="tile" type="button" on:click={exportData} disabled={!gameProfiles?.mai2 || exportLoading || !$FEATURE_FLAGS.export}>
          <span class="tile-icon tone-blue">{#if exportLoading}<Spinner />{:else}<Icon icon="solar:file-download-bold-duotone" />{/if}</span>
          <span class="tile-copy"><strong>{exportLoading ? "正在导出…" : "导出舞萌 DX 存档"}</strong><small>{!$FEATURE_FLAGS.export ? "管理员暂时关闭了数据导出" : gameProfiles ? (gameProfiles.mai2 ? "下载 JSON 文件，可用于备份或迁移" : "还没有舞萌 DX 存档可导出") : "正在读取存档…"}</small></span>
          <Icon class="arrow" icon="solar:download-minimalistic-bold-duotone" />
        </button>
      </div>
      <div class="profile-status" aria-label="游戏档案状态">
        {#each Object.keys(gameLabels) as game}
          <span class="badge" class:success={!!gameProfiles?.[game as GameName]}>
            <i class="dot" class:success={!!gameProfiles?.[game as GameName]}></i>{gameLabels[game as GameName]} · {gameProfiles?.[game as GameName] ? "已有档案" : "暂无档案"}
          </span>
        {/each}
      </div>
    </section>
  {:else if !error}
    <div class="dashboard-skeleton" aria-hidden="true">
      <div class="row"><span class="skeleton" style="width:64px;height:64px;border-radius:50%"></span><span class="stack" style="gap:8px"><span class="skeleton" style="width:90px;height:14px"></span><span class="skeleton" style="width:200px;height:28px"></span></span></div>
      <div class="stats">{#each [1, 2, 3] as _}<span class="skeleton" style="height:132px;border-radius:16px"></span>{/each}</div>
      <div class="tile-grid">{#each [1, 2, 3, 4] as _}<span class="skeleton" style="height:72px;border-radius:14px"></span>{/each}</div>
    </div>
  {/if}
</main>

<StatusOverlays {error} />

<style lang="sass">
  @use "../vars"

  .dashboard-header
    position: relative
    display: flex
    align-items: center
    justify-content: space-between
    gap: 16px
    flex-wrap: wrap
    padding: 22px 24px
    border: 1px solid var(--border-strong)
    border-radius: var(--radius-xl)
    background: linear-gradient(125deg, color-mix(in srgb, var(--primary) 12%, var(--surface)) 0%, var(--surface) 52%, color-mix(in srgb, var(--accent) 10%, var(--surface)) 100%)
    backdrop-filter: blur(var(--glass-blur)) saturate(1.45)
    -webkit-backdrop-filter: blur(var(--glass-blur)) saturate(1.45)
    box-shadow: var(--shadow-md)
    overflow: hidden

    &::before
      content: ""
      position: absolute
      top: 0
      right: 18%
      left: 18%
      height: 1.5px
      background: linear-gradient(90deg, transparent, var(--primary), var(--accent), transparent)
      opacity: 0.75
      pointer-events: none

  .identity
    display: flex
    align-items: center
    gap: 16px
    min-width: 0
    color: var(--text)
    text-decoration: none

    &:hover
      color: var(--text)
      text-decoration: none

      img
        box-shadow: 0 0 0 3px var(--surface-solid), 0 0 0 5px var(--primary), 0 0 24px var(--primary-glow)

    img
      width: 68px
      height: 68px
      flex: 0 0 68px
      border-radius: 50%
      object-fit: cover
      background: var(--surface-2)
      box-shadow: 0 0 0 3px var(--surface-solid), 0 0 0 4.5px color-mix(in srgb, var(--primary) 55%, transparent), 0 0 20px color-mix(in srgb, var(--primary) 24%, transparent)
      transition: box-shadow 0.22s ease

    div
      display: grid
      gap: 2px
      min-width: 0

    h1
      margin: 0
      overflow: hidden
      text-overflow: ellipsis
      white-space: nowrap

    span
      overflow: hidden
      font-size: 0.86rem
      text-overflow: ellipsis
      white-space: nowrap

  .header-actions
    display: flex
    gap: 8px

  .stats
    display: grid
    grid-template-columns: repeat(3, minmax(0, 1fr))
    gap: 14px

  .stat
    position: relative
    display: grid
    grid-template-columns: auto 1fr
    align-items: center
    gap: 4px 14px
    padding: 20px
    border: 1px solid var(--border)
    border-radius: var(--radius-lg)
    color: var(--text)
    background: var(--surface)
    backdrop-filter: blur(var(--glass-blur)) saturate(1.4)
    -webkit-backdrop-filter: blur(var(--glass-blur)) saturate(1.4)
    box-shadow: var(--shadow-sm)
    text-decoration: none
    overflow: hidden
    transition: vars.$transition

    &:hover
      border-color: color-mix(in srgb, var(--primary) 45%, var(--border-strong))
      color: var(--text)
      background: var(--surface-hover)
      box-shadow: var(--shadow-md), 0 0 24px color-mix(in srgb, var(--primary) 16%, transparent)
      text-decoration: none
      transform: translateY(-2px)

      .stat-link :global(svg)
        transform: translateX(3px)

    .stat-icon
      grid-row: span 2

    strong
      font-size: 1.65rem
      line-height: 1.2

      small
        color: var(--text-3)
        font-size: 0.9rem
        font-weight: 500

  .stat-label
    align-self: end
    color: var(--text-2)
    font-size: 0.84rem

  .stat-link
    display: inline-flex
    align-items: center
    gap: 2px
    grid-column: 1 / -1
    margin-top: 12px
    padding-top: 12px
    border-top: 1px solid var(--border)
    color: var(--primary)
    font-size: 0.84rem
    font-weight: 600

    :global(svg)
      transition: transform 0.2s var(--ease)

  .stat-skeleton
    display: inline-block
    width: 48px
    height: 26px

  .stat-icon
    display: grid
    place-items: center
    width: 46px
    height: 46px
    flex: 0 0 46px
    border: 1px solid transparent
    border-radius: var(--radius)
    font-size: 1.42rem

  .tile-grid
    display: grid
    grid-template-columns: repeat(auto-fill, minmax(300px, 1fr))
    gap: 12px

  .profile-status
    display: flex
    flex-wrap: wrap
    gap: 8px

  .dashboard-skeleton
    display: flex
    flex-direction: column
    gap: 24px

  @media (max-width: vars.$w-tablet)
    .stats
      grid-template-columns: 1fr 1fr 1fr
      gap: 10px

    .stat
      grid-template-columns: 1fr
      padding: 14px

      .stat-icon
        grid-row: auto
        width: 36px
        height: 36px
        font-size: 1.15rem

      .stat-link
        display: none

      strong
        font-size: 1.3rem

  @media (max-width: vars.$w-mobile)
    .header-actions
      display: none

    .identity img
      width: 54px
      height: 54px
      flex-basis: 54px

    .tile-grid
      grid-template-columns: 1fr
</style>
