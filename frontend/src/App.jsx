import React, { useCallback, useEffect, useState } from 'react';
import { Activity, ArrowDownLeft, ArrowLeftRight, ArrowRight, ArrowUpRight, Bell, ChartNoAxesCombined, Check, ChevronRight, CircleHelp, CreditCard, Eye, EyeOff, Home, LockKeyhole, LogOut, Mail, Menu, MessageCircle, MoreHorizontal, Phone, Plus, Search, Send, ShieldCheck, Sparkles, User, Wallet as WalletIcon, X } from 'lucide-react';
import { api } from './services/api.js';
import { useAuth } from './context/AuthContext.jsx';

const money = (v = 0) => new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', maximumFractionDigits: 2 }).format(Number(v || 0));
const date = value => value ? new Intl.DateTimeFormat('en-IN', { day: '2-digit', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit' }).format(new Date(value)) : '';
const initials = name => (name || 'U').split(' ').map(x => x[0]).slice(0, 2).join('').toUpperCase();
const DEMO_CONTACTS = [{ name: 'ONKAR', phone: '8762439185' }, { name: 'ANANDA', phone: '9874036217' }, { name: 'OM', phone: '9126843750' }, { name: 'RAM', phone: '9982734615' }, { name: 'AMIT', phone: '8765403281' }];
const PENDING_STATUSES = ['CREATED', 'RESERVATION_PENDING', 'PROCESSING', 'PENDING', 'UNKNOWN', 'MANUAL_REVIEW', 'SETTLEMENT_PENDING', 'RELEASE_PENDING'];

function mergeTransactions(primary = [], recent = []) {
  const byId = new Map();
  for (const item of primary) if (item?.transactionId) byId.set(item.transactionId, item);
  for (const item of recent) {
    if (item?.transactionId && !byId.has(item.transactionId)) byId.set(item.transactionId, item);
  }
  return Array.from(byId.values()).sort((a, b) => new Date(b.createdAt) - new Date(a.createdAt));
}

export default function App() {
  const { user, updateUser, logout } = useAuth();
  const [screen, setScreen] = useState('Dashboard');
  const [dashboard, setDashboard] = useState(null);
  const [transactions, setTransactions] = useState([]);
  const [notifications, setNotifications] = useState([]);
  const [toast, setToast] = useState('');
  const [busy, setBusy] = useState(false);
  const [mobileNav, setMobileNav] = useState(false);

  const notify = message => { setToast(message); setTimeout(() => setToast(''), 3800); };

  const refresh = useCallback(async () => {
    if (!user) return;
    try {
      const [dRes, tRes, nRes] = await Promise.allSettled([
        api('/dashboard'),
        api(`/payments/user/${user.id}`),
        api('/notifications'),
      ]);
      if (dRes.status === 'fulfilled') {
        setDashboard(dRes.value);
      } else {
        notify(dRes.reason.message);
      }
      const txList = tRes.status === 'fulfilled' ? tRes.value : [];
      const recent = dRes.status === 'fulfilled' ? (dRes.value?.recentTransactions || []) : [];
      setTransactions(mergeTransactions(txList, recent));
      if (nRes.status === 'fulfilled') {
        setNotifications(nRes.value);
      }
    } catch (e) {
      notify(e.message);
    }
  }, [user]);

  useEffect(() => { refresh(); }, [refresh]);

  if (!user) return <Auth />;

  const nav = [
    ['Dashboard', 'Dashboard', Home],
    ['My Wallets', 'Wallet', WalletIcon],
    ['Activity', 'Transactions', ArrowLeftRight],
    ['Analytics', 'Insights', ChartNoAxesCombined],
    ['Messages', 'Notifications', MessageCircle],
    ['Payouts', 'Send money', Send],
    ['Profile', 'Profile', User],
    ...(user.role === 'ADMIN' ? [['Security', 'Admin', ShieldCheck]] : []),
  ];

  return (
    <div className="app-shell">
      <aside className={`sidebar ${mobileNav ? 'show' : ''}`}>
        <a className="brand" onClick={() => setScreen('Dashboard')}><span className="brand-mark"><Activity size={18}/></span><span>payflow<span className="brand-dot">.</span></span></a>
        <div className="side-label">WORKSPACE</div>
        <nav>
          {nav.map(([label, destination, Icon]) => (
            <button key={label} className={`nav-link ${screen === destination ? 'active' : ''}`} onClick={() => { setScreen(destination); setMobileNav(false); }}>
              <Icon size={18}/><span>{label}</span>
              {label === 'Messages' && notifications.some(n => !n.read) && <span className="nav-new">{notifications.filter(n => !n.read).length}</span>}
              {label === 'Payouts' && <span className="nav-new">NEW</span>}
            </button>
          ))}
        </nav>
        <div className="sidebar-bottom">
          <div className="security-note"><ShieldCheck size={17}/><div><b>Your money is protected</b><span>256-bit secure transfers</span></div></div>
          <button className="profile-row" onClick={logout} title="Sign out">
            <span className="avatar">{initials(user.name)}</span>
            <span className="profile-copy"><b>{user.name}</b><small>{user.email}</small></span>
            <LogOut size={16}/>
          </button>
        </div>
      </aside>
      {mobileNav && <button className="mobile-scrim" onClick={() => setMobileNav(false)} aria-label="Close menu"/>}
      <main className="main-area">
        <header className="topbar">
          <button className="icon-button mobile-menu" onClick={() => setMobileNav(true)} aria-label="Open menu"><Menu size={19}/></button>
          <div className="breadcrumb">PayFlow <ChevronRight size={14}/> <b>{screen}</b></div>
          <div className="top-actions">
            <button className="icon-button" onClick={() => setScreen('Notifications')} title="Notifications"><Bell size={18}/>{notifications.some(n => !n.read) && <i className="unread-dot"/>}</button>
            <span className="top-divider"/>
            <button className="top-user" style={{ background: 'transparent', border: 0, cursor: 'pointer' }} onClick={() => setScreen('Profile')} title="Profile">
              <span className="avatar small">{initials(user.name)}</span><span>{user.name.split(' ')[0]}</span>
            </button>
          </div>
        </header>
        <div className="page-content">
          {screen === 'Dashboard' && <Dashboard user={user} data={dashboard} items={transactions} onNavigate={setScreen} />}
          {screen === 'Wallet' && <Wallet data={dashboard?.wallet} busy={busy} setBusy={setBusy} onDone={async m => { notify(m); await refresh(); }} />}
          {screen === 'Send money' && <SendMoney user={user} busy={busy} setBusy={setBusy} onDone={async m => { notify(m); await refresh(); setTimeout(refresh, 1600); setScreen('Transactions'); }} />}
          {screen === 'Transactions' && <Transactions userId={user.id} items={transactions} onRefresh={refresh} />}
          {screen === 'Insights' && <Insights user={user} />}
          {screen === 'Notifications' && <Notifications items={notifications} onRead={async id => { await api(`/notifications/${id}/read`, { method: 'PUT' }); await refresh(); }} onReadAll={async () => { await api('/notifications/read-all', { method: 'PUT' }); await refresh(); }} />}
          {screen === 'Profile' && <Profile user={user} onUpdate={u => { updateUser(u); notify('Profile updated.'); }} />}
          {screen === 'Admin' && user.role === 'ADMIN' && <Admin />}
        </div>
      </main>
      {toast && <div className="toast"><Check size={17}/>{toast}<button onClick={() => setToast('')}><X size={15}/></button></div>}
    </div>
  );
}

function Auth() {
  const [mode, setMode] = useState('login');
  const [form, setForm] = useState({ name: '', email: '', password: '', phoneNumber: '' });
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [showPassword, setShowPassword] = useState(false);
  const [remember, setRemember] = useState(true);
  const { login, register, authenticate } = useAuth();

  const submit = async e => {
    e.preventDefault();
    setError('');
    setBusy(true);
    try {
      const auth = mode === 'login' ? await login(form) : await register(form);
      authenticate(auth, remember);
    } catch (x) {
      setError(x.message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="auth-screen">
      <section className="auth-art">
        <a className="auth-brand"><span className="brand-mark"><Activity size={18}/></span><span>payflow<span>.</span></span></a>
        <div className="auth-art-copy">
          <div className="auth-eyebrow"><i/> YOUR MONEY, IN MOTION</div>
          <h1>Everyday money.<br/><em>Made effortless.</em></h1>
          <p>One calm place for your wallet, payments and spending insights.</p>
          <div className="auth-benefits">
            <div><span><CreditCard size={17}/></span><div><b>Secure Payments</b><small>Safe & encrypted</small></div></div>
            <div><span><ArrowRight size={17}/></span><div><b>Instant Transfers</b><small>Fast and reliable</small></div></div>
            <div><span><ChartNoAxesCombined size={17}/></span><div><b>Smart Insights</b><small>Track your spending</small></div></div>
            <div><span><ShieldCheck size={17}/></span><div><b>Built for You</b><small>Simple. Secure. Yours.</small></div></div>
          </div>
        </div>
        <div className="auth-visual" aria-hidden="true">
          <div className="auth-orbit orbit-a"/><div className="auth-orbit orbit-b"/>
          <div className="orbit-icon rupee">₹</div><div className="orbit-icon plane">➤</div><div className="orbit-icon bars">▮</div>
          <div className="phone-mock">
            <div className="phone-notch"/><div className="phone-label">Total Balance</div>
            <div className="phone-total">₹ 24,850</div><div className="phone-change">↗ 12%</div>
            <svg viewBox="0 0 220 64" preserveAspectRatio="none"><path d="M0 52 C18 48 20 30 37 39 S59 57 77 43 S100 14 117 29 S146 51 163 35 S190 4 220 12"/></svg>
            <div className="phone-card"><div>payflow.</div><b>▰ •••• •••• 1234</b><small>VISA</small></div>
          </div>
        </div>
        <span className="auth-art-foot">PAYMENTS, WITH A LITTLE MORE CLARITY.</span>
      </section>
      <section className="auth-panel">
        <div className="auth-panel-tag">YOUR MONEY, IN MOTION <i/></div>
        <div className="auth-card">
          <div className="auth-kicker">{mode === 'login' ? 'WELCOME BACK' : 'GET STARTED'}<span/></div>
          <h2>{mode === 'login' ? <>Good to see <em>you.</em></> : <>Make room for <em>better money.</em></>}</h2>
          <p className="auth-sub">{mode === 'login' ? 'Sign in to continue to your account.' : 'Create your account in just a moment.'}</p>
          <form onSubmit={submit} className="auth-fields">
            {mode === 'register' && <>
              <label>Full name<div className="auth-input"><CreditCard size={16}/><input autoComplete="name" placeholder="e.g. Asha Mehta" required value={form.name} onChange={e => setForm({ ...form, name: e.target.value })}/></div></label>
              <label>Mobile number<div className="auth-input"><Phone size={16}/><input type="tel" autoComplete="tel" placeholder="10-digit number" pattern="[6-9][0-9]{9}" maxLength={10} required value={form.phoneNumber} onChange={e => setForm({ ...form, phoneNumber: e.target.value.replace(/\D/g, '').slice(0, 10) })}/></div></label>
            </>}
            <label>Email address<div className="auth-input"><Mail size={16}/><input type="email" autoComplete="email" placeholder="you@example.com" required value={form.email} onChange={e => setForm({ ...form, email: e.target.value })}/></div></label>
            <label>Password<div className="auth-input"><LockKeyhole size={16}/><input type={showPassword ? 'text' : 'password'} autoComplete={mode === 'login' ? 'current-password' : 'new-password'} placeholder={mode === 'register' ? 'At least 8 characters' : 'Enter your password'} minLength={mode === 'register' ? 8 : 1} required value={form.password} onChange={e => setForm({ ...form, password: e.target.value })}/><button type="button" onClick={() => setShowPassword(!showPassword)} aria-label={showPassword ? 'Hide password' : 'Show password'}>{showPassword ? <EyeOff size={17}/> : <Eye size={17}/>}</button></div></label>
            {mode === 'login' && <div className="auth-options"><label><input type="checkbox" checked={remember} onChange={e => setRemember(e.target.checked)}/> Keep me signed in</label><button type="button" onClick={() => setError('Password reset is not configured yet.')}>Forgot password?</button></div>}
            {error && <div className="auth-error">{error}</div>}
            <button className="auth-submit" disabled={busy}>{busy ? 'Please wait…' : mode === 'login' ? 'Sign in' : 'Create account'}<ArrowRight size={17}/></button>
          </form>
          <div className="auth-switch">{mode === 'login' ? 'New to PayFlow?' : 'Already have an account?'} <button onClick={() => { setMode(mode === 'login' ? 'register' : 'login'); setError(''); }}>{mode === 'login' ? 'Create an account' : 'Sign in'}</button></div>
          <div className="auth-legal"><ShieldCheck size={15}/> Your information is encrypted and kept private.</div>
        </div>
      </section>
    </div>
  );
}

function Dashboard({ user, data, items, onNavigate }) {
  const trend = data?.monthTrend || [];
  const now = new Date();
  const sameMonth = value => { const d = new Date(value); return d.getMonth() === now.getMonth() && d.getFullYear() === now.getFullYear(); };
  const incoming = items.filter(x => x.receiverId === user.id && x.senderId !== user.id && x.status === 'SUCCESS' && sameMonth(x.createdAt)).reduce((n, x) => n + Number(x.amount), 0);
  const deposits = items.filter(x => x.senderId === user.id && x.status === 'SUCCESS' && x.category === 'Wallet' && /deposit/i.test(x.description) && sameMonth(x.createdAt)).reduce((n, x) => n + Number(x.amount), 0);
  const chartValues = trend.map(p => Number(p.amount) || 0);
  const chartMax = Math.max(1, ...chartValues);
  const chartPoints = chartValues.map((value, index) => ({ x: 24 + (index * (652 / Math.max(1, chartValues.length - 1))), y: 184 - (value / chartMax * 112) }));
  const linePath = chartPoints.length ? chartPoints.map((point, index) => (index ? 'L ' : 'M ') + point.x + ' ' + point.y).join(' ') : 'M 24 184 L 676 184';
  const fillPath = chartPoints.length ? linePath + ' L ' + chartPoints[chartPoints.length - 1].x + ' 196 L 24 196 Z' : 'M 24 184 L 676 184 L 676 196 L 24 196 Z';
  const days = Array.from({ length: 7 }, (_, index) => {
    const day = new Date();
    day.setDate(day.getDate() - (6 - index));
    const spent = items.filter(x => x.senderId === user.id && x.senderId !== x.receiverId && x.status === 'SUCCESS' && new Date(x.createdAt).toDateString() === day.toDateString()).reduce((total, x) => total + Number(x.amount), 0);
    return { day, spent };
  });
  const weekMax = Math.max(1, ...days.map(item => item.spent));

  return (
    <>
      <div className="welcome-row dashboard-welcome">
        <div>
          <div className="eyebrow muted">{new Intl.DateTimeFormat('en-IN', { weekday: 'long', day: '2-digit', month: 'long', year: 'numeric' }).format(now).toUpperCase()}</div>
          <h1>Good day, {user.name.split(' ')[0]} <span className="wave">✳</span></h1>
          <p>Your money, at a glance.</p>
        </div>
        <button className="primary-button" onClick={() => onNavigate('Send money')}><Plus size={17}/> New transfer</button>
      </div>
      <section className="dashboard-stat-grid">
        <SummaryStat title="Spent this month" amount={money(data?.monthSpent)} color="blue" detail="Successful transfers"/>
        <SummaryStat title="Received this month" amount={money(incoming)} color="green" detail="Incoming transfers"/>
        <SummaryStat title="Added this month" amount={money(deposits)} color="pink" detail="Demo wallet deposits"/>
      </section>
      <div className="dashboard-grid">
        <div className="dashboard-primary">
          <section className="dashboard-panel flow-panel">
            <div className="dashboard-panel-head"><div><h2>Money Flow</h2><p>Monthly outgoing transfers</p></div><span className="flow-legend"><i/> Expenses</span></div>
            <div className="flow-chart-wrap">
              <div className="flow-y-labels">
                <span>{money(chartMax).replace(/\.\d{2}$/, '')}</span>
                <span>{money(chartMax * .75).replace(/\.\d{2}$/, '')}</span>
                <span>{money(chartMax * .5).replace(/\.\d{2}$/, '')}</span>
                <span>{money(chartMax * .25).replace(/\.\d{2}$/, '')}</span>
                <span>₹0</span>
              </div>
              <svg className="flow-chart" viewBox="0 0 700 220" role="img" aria-label="Monthly spending flow chart" preserveAspectRatio="none">
                <defs><linearGradient id="flowFill" x1="0" x2="0" y1="0" y2="1"><stop offset="0%" stopColor="#7655f8" stopOpacity=".2"/><stop offset="100%" stopColor="#7655f8" stopOpacity=".015"/></linearGradient></defs>
                {[38, 76, 114, 152, 190].map(y => <line key={y} x1="24" x2="676" y1={y} y2={y} className="chart-gridline"/>)}
                <path d={fillPath} fill="url(#flowFill)"/><path d={linePath} className="flow-line"/>
                {chartPoints.length > 0 && <><line x1={chartPoints[chartPoints.length - 1].x} x2={chartPoints[chartPoints.length - 1].x} y1={chartPoints[chartPoints.length - 1].y} y2="196" className="chart-marker-line"/><circle cx={chartPoints[chartPoints.length - 1].x} cy={chartPoints[chartPoints.length - 1].y} r="5" className="chart-marker"/></>}
              </svg>
            </div>
            <div className="flow-months">{trend.length ? trend.map(point => <span key={point.month}>{point.month.slice(0, 3)}</span>) : ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun'].map(month => <span key={month}>{month}</span>)}</div>
          </section>
          <section className="dashboard-panel recent-panel">
            <div className="dashboard-panel-head"><div><h2>Recent transactions</h2><p>Your latest wallet activity</p></div><button className="dashboard-view-all" onClick={() => onNavigate('Transactions')}>View all <ChevronRight size={14}/></button></div>
            <TransactionRows items={(data?.recentTransactions || []).slice(0, 5)} userId={user.id} onSelect={() => onNavigate('Transactions')} onEmpty={() => onNavigate('Send money')}/>
          </section>
        </div>
        <aside className="dashboard-rail">
          <section className="dashboard-panel wallet-widget">
            <div className="wallet-widget-head"><h3>Wallet</h3><button className="icon-button" onClick={() => onNavigate('Wallet')} aria-label="Wallet actions"><MoreHorizontal size={18}/></button></div>
            <button className="payflow-card-preview" onClick={() => onNavigate('Wallet')} aria-label="Open wallet">
              <span className="card-brand"><span className="card-brand-mark"><Activity size={13}/></span> PayFlow</span>
              <b>••••  ••••  ••••  DEMO</b>
              <span className="card-bottom"><span>{user.name.toUpperCase()}<small>DEMO WALLET</small></span><span>INR</span></span>
              <i className="card-orb orb-one"/><i className="card-orb orb-two"/>
            </button>
            <div className="wallet-widget-balance"><span>Available balance</span><b>{money(data?.wallet?.balance)}</b></div>
            {Number(data?.wallet?.holdBalance || 0) > 0 && (
              <div className="wallet-widget-balance" style={{ paddingTop: 0 }}><span>Reserved in HOLD</span><b>{money(data?.wallet?.holdBalance)}</b></div>
            )}
            <div className="wallet-shortcuts">
              <QuickAction icon={Send} label="Send" onClick={() => onNavigate('Send money')}/>
              <QuickAction icon={ArrowDownLeft} label="Add money" onClick={() => onNavigate('Wallet')}/>
              <QuickAction icon={ChartNoAxesCombined} label="Insights" onClick={() => onNavigate('Insights')}/>
              <QuickAction icon={ArrowLeftRight} label="Activity" onClick={() => onNavigate('Transactions')}/>
            </div>
          </section>
          <section className="dashboard-panel weekly-panel">
            <div className="dashboard-panel-head"><div><span className="panel-kicker">STATISTICS</span><h2>This week</h2></div><span className="weekly-period">7 days</span></div>
            <div className="weekly-chart">{days.map(({ day, spent }) => <div className="weekly-column" key={day.toISOString()} title={day.toLocaleDateString('en-IN', { weekday: 'long' }) + ': ' + money(spent)}><span className={day.toDateString() === now.toDateString() ? 'today' : ''} style={{ height: Math.max(5, spent / weekMax * 100) + '%' }}/><small>{new Intl.DateTimeFormat('en-IN', { weekday: 'short' }).format(day)}</small></div>)}</div>
            <div className="weekly-total"><span>Spent this week</span><b>{money(days.reduce((total, item) => total + item.spent, 0))}</b></div>
          </section>
          <button className="insight-promo" onClick={() => onNavigate('Insights')}><span><Sparkles size={17}/></span><div><b>Smarter spending</b><small>See your AI spending insights</small></div><ChevronRight size={16}/></button>
        </aside>
      </div>
    </>
  );
}

function SummaryStat({ title, amount, color, detail }) {
  const paths = {
    blue: 'M2 27 C12 24 12 10 20 17 S29 31 37 19 S45 9 51 16 S58 28 66 10 S76 15 82 6',
    green: 'M2 25 C10 20 12 27 19 19 S26 22 33 17 S41 25 48 8 S58 16 64 11 S74 14 82 4',
    pink: 'M2 18 L9 10 L16 26 L24 8 L31 27 L39 12 L47 28 L55 6 L63 25 L71 14 L82 20',
  };
  return <article className={'dashboard-stat ' + color}><div><span>{title}</span><b>{amount}</b><small>{detail}</small></div><svg viewBox="0 0 84 34" preserveAspectRatio="none" aria-hidden="true"><path d={paths[color]}/></svg></article>;
}
function QuickAction({ icon: Icon, label, onClick }) { return <button onClick={onClick}><span><Icon size={16}/></span><small>{label}</small></button>; }
function Metric({ icon: Icon, label, value, note, compact }) { return <article className="metric-card"><div className="metric-top"><span>{label}</span><Icon size={16}/></div><div className={`metric-value ${compact ? 'small-value' : ''}`}>{value}</div><div className="metric-note"><i/> {note}</div></article>; }

function Wallet({ data, busy, setBusy, onDone }) {
  const [amount, setAmount] = useState('');
  const [action, setAction] = useState('deposit');
  const [err, alertError] = useState('');
  const [ledger, setLedger] = useState([]);

  const loadLedger = useCallback(async () => {
    try { setLedger(await api('/wallet/ledger')); } catch { setLedger([]); }
  }, []);

  useEffect(() => { loadLedger(); }, [loadLedger, data?.balance, data?.holdBalance]);

  const submit = async e => {
    e.preventDefault();
    alertError('');
    setBusy(true);
    const fingerprint = `${action}:${Number(amount).toFixed(2)}`;
    const storageKey = `payflow-wallet-idempotency:${fingerprint}`;
    let key = sessionStorage.getItem(storageKey);
    if (!key) { key = crypto.randomUUID(); sessionStorage.setItem(storageKey, key); }
    try {
      await api(`/wallet/${action}`, { method: 'POST', headers: { 'Idempotency-Key': key }, body: JSON.stringify({ amount: Number(amount) }) });
      sessionStorage.removeItem(storageKey);
      setAmount('');
      await onDone(action === 'deposit' ? 'Money added to your wallet.' : 'Withdrawal completed.');
      await loadLedger();
    } catch (e) {
      sessionStorage.removeItem(storageKey);
      alertError(e.message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <>
      <PageTitle eyebrow="YOUR MONEY, READY" title="Wallet" subtitle="A clear view of your available balance, HOLD funds, and double-entry ledger."/>
      <div className="wallet-layout">
        <div className="wallet-main-card">
          <div className="wallet-balance-label">AVAILABLE BALANCE <span>INR · ACTIVE</span></div>
          <div className="wallet-big-balance">{money(data?.balance)}</div>
          <div style={{ marginTop: 10, opacity: 0.9, fontSize: 14 }}>Reserved in HOLD: <b>{money(data?.holdBalance)}</b></div>
          <div className="wallet-card-foot"><span><ShieldCheck size={16}/> Protected wallet</span><span>Double-entry ledger</span></div>
        </div>
        <section className="section-card wallet-action">
          <div className="eyebrow muted">WALLET ACTIONS</div>
          <div className="segmented">
            <button type="button" className={action === 'deposit' ? 'selected' : ''} onClick={() => { setAction('deposit'); alertError(''); }}><ArrowDownLeft size={16}/> Add money</button>
            <button type="button" className={action === 'withdraw' ? 'selected' : ''} onClick={() => { setAction('withdraw'); alertError(''); }}><ArrowUpRight size={16}/> Withdraw</button>
          </div>
          <form className="form-stack" onSubmit={submit}>
            <label>Amount<input type="number" min="0.01" step="0.01" required placeholder="0.00" value={amount} onChange={e => setAmount(e.target.value)}/></label>
            {err && <div className="form-error">{err}</div>}
            <button className="primary-button full" disabled={busy}>{busy ? 'Processing…' : action === 'deposit' ? 'Add to wallet' : 'Withdraw funds'}<ChevronRight size={16}/></button>
          </form>
          <p className="fine-print"><CircleHelp size={14}/> Deposits in this demo version are simulated credits.</p>
        </section>
      </div>
      <section className="section-card" style={{ marginTop: 16 }}>
        <div className="section-head"><div><div className="eyebrow muted">DOUBLE-ENTRY ACCOUNTING</div><h2>Recent ledger entries</h2></div><button className="outline-button" onClick={loadLedger}>Refresh</button></div>
        {ledger.length ? (
          <div className="transaction-list">
            {ledger.slice(0, 12).map((entry, idx) => (
              <div className="transaction-row" key={`${entry.journalId}-${entry.side}-${idx}`}>
                <span className={`tx-icon ${entry.side === 'CREDIT' ? 'received' : ''}`}>{entry.side === 'CREDIT' ? <ArrowDownLeft size={17}/> : <ArrowUpRight size={17}/>}</span>
                <span className="tx-main"><b>{entry.operation} · {entry.side}</b><small>{date(entry.createdAt)} <i>·</i> Journal {entry.journalId.slice(0, 8)}…</small></span>
                <span className="tx-amount"><b className={entry.side === 'CREDIT' ? 'incoming' : ''}>{entry.side === 'CREDIT' ? '+' : '−'}{money(entry.amount)}</b><small>{entry.commandId.slice(0, 12)}</small></span>
              </div>
            ))}
          </div>
        ) : <div className="empty-state compact-empty"><h3>No ledger postings yet</h3><p>Add money or send a transfer to inspect immutable debit/credit entries.</p></div>}
      </section>
    </>
  );
}

function SendMoney({ user, busy, setBusy, onDone }) {
  const [query, setQuery] = useState('');
  const [recipient, setRecipient] = useState(null);
  const [amount, setAmount] = useState('');
  const [description, setDescription] = useState('');
  const [scenario, setScenario] = useState('IMMEDIATE_SUCCESS');
  const [err, setErr] = useState('');
  const [looking, setLooking] = useState(false);
  const category = classify(description);

  const lookupValue = async (value, contactName) => {
    setErr('');
    setLooking(true);
    try {
      const encoded = encodeURIComponent(value);
      const alias = contactName ? `&contactName=${encodeURIComponent(contactName)}` : '';
      setRecipient(await api(`/users/lookup?query=${encoded}&emailToFind=${encoded}${alias}`));
    } catch (x) {
      setRecipient(null);
      setErr(x.message);
    } finally {
      setLooking(false);
    }
  };

  const lookup = async e => { e.preventDefault(); await lookupValue(query); };

  const submit = async e => {
    e.preventDefault();
    if (!recipient) return;
    setErr('');
    setBusy(true);
    const fingerprint = JSON.stringify([user.id, recipient.id, Number(amount), description.trim(), scenario]);
    const storageKey = `payflow-idempotency:${fingerprint}`;
    let key = sessionStorage.getItem(storageKey);
    if (!key) { key = crypto.randomUUID(); sessionStorage.setItem(storageKey, key); }
    try {
      const result = await api('/payments', {
        method: 'POST',
        headers: { 'Idempotency-Key': key },
        body: JSON.stringify({ receiverId: recipient.id, amount: Number(amount), description, gatewayScenario: scenario }),
      });
      const pending = PENDING_STATUSES.includes(result.status);
      if (!pending) sessionStorage.removeItem(storageKey);
      const message = pending
        ? `Payment confirmation is pending (${result.status}). Your funds stay protected in HOLD—do not send again. Reference ${result.transactionId}.`
        : result.status === 'FAILED'
          ? `Transfer failed and HOLD was released safely. Transaction ${result.transactionId}.`
          : `₹${Number(amount).toLocaleString('en-IN')} sent to ${recipient.name}.`;
      await onDone(message);
    } catch (x) {
      if (/insufficient|cannot|invalid|choose/i.test(x.message)) sessionStorage.removeItem(storageKey);
      setErr(x.message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <>
      <PageTitle eyebrow="FAST AND THOUGHTFUL" title="Send money" subtitle="Choose a saved demo contact or enter any phone number."/>
      <div className="send-layout">
        <section className="section-card send-form-card">
          <div className="step-label"><span>01</span> RECIPIENT</div>
          {!recipient ? (
            <>
              <form className="lookup-form" onSubmit={lookup}>
                <label>Mobile number<div className="search-field"><Search size={17}/><input type="tel" inputMode="numeric" pattern="[0-9+() -]+" required placeholder="Enter phone number" value={query} onChange={e => setQuery(e.target.value)}/><button className="outline-button" disabled={looking}>{looking ? 'Looking…' : 'Find user'}</button></div></label>
                <small className="contact-hint">Any number creates a local demo recipient if no account matches.</small>
              </form>
              <div className="demo-contacts">
                <div className="demo-contacts-head"><span>SAVED DEMO CONTACTS</span><small>Demo only · no real payment is sent</small></div>
                <div className="demo-contact-grid">
                  {DEMO_CONTACTS.map(contact => (
                    <button type="button" className="demo-contact" key={contact.name} disabled={looking} onClick={() => { setQuery(contact.phone); lookupValue(contact.phone, contact.name); }}>
                      <span className="avatar small">{initials(contact.name)}</span>
                      <span className="demo-contact-copy"><b>{contact.name}</b><small>{contact.phone}</small></span>
                      <ChevronRight size={15}/>
                    </button>
                  ))}
                </div>
              </div>
            </>
          ) : (
            <div className="recipient-chip">
              <span className="avatar">{initials(recipient.name)}</span>
              <div><b>{recipient.name}</b><small>{recipient.phoneNumber || 'PayFlow user'}</small></div>
              <button type="button" onClick={() => { setRecipient(null); setAmount(''); setErr(''); }}><X size={16}/></button>
            </div>
          )}
          {recipient && (
            <form className="form-stack transfer-fields" onSubmit={submit}>
              <div className="step-label"><span>02</span> TRANSFER DETAILS</div>
              <label>Amount<input type="number" min="0.01" step="0.01" required placeholder="0.00" value={amount} onChange={e => setAmount(e.target.value)}/></label>
              <label>What's this for?<textarea rows="3" placeholder="e.g. Dinner at Rahul's place" value={description} onChange={e => setDescription(e.target.value)}/></label>
              {description.trim() && <div className="category-preview"><Sparkles size={15}/><span>PayFlow thinks this is <b>{category}</b></span></div>}
              <label>PayRescue demo scenario
                <select value={scenario} onChange={e => setScenario(e.target.value)}>
                  <option value="IMMEDIATE_SUCCESS">Immediate success</option>
                  <option value="DELAYED_SUCCESS">Delayed success (about 3 minutes)</option>
                  <option value="DECLINE_ONCE">Decline once, then retry</option>
                  <option value="NO_RESPONSE">No response (manual review at deadline)</option>
                  <option value="LATE_SUCCESS">Late success (held for reconciliation)</option>
                  <option value="IMMEDIATE_FAILURE">Gateway failure (reverse hold)</option>
                </select>
              </label>
              <small className="contact-hint">Mock gateway only. It does not contact a bank or send real money.</small>
              {err && <div className="form-error">{err}</div>}
              <button className="primary-button full" disabled={busy}>{busy ? 'Sending securely…' : 'Review & send'}<Send size={16}/></button>
            </form>
          )}
          {!recipient && err && <div className="form-error spaced">{err}</div>}
          <div className="fine-print"><ShieldCheck size={14}/> Transfers are idempotent and recorded with a timestamped payment journey.</div>
        </section>
        <aside className="transfer-aside">
          <div className="aside-icon"><ArrowLeftRight size={20}/></div>
          <h3>Thoughtful transfers.</h3>
          <p>Every payment is validated and recorded, so you can follow it from request through completion.</p>
          <div className="aside-stage"><span>01</span><div><b>Request received</b><small>Idempotency key protects retries.</small></div><Check size={15}/></div>
          <div className="aside-stage"><span>02</span><div><b>Funds reserved in HOLD</b><small>Double-entry journal locks balance.</small></div><Check size={15}/></div>
          <div className="aside-stage"><span>03</span><div><b>PayRescue & Kafka journey</b><small>Track recovery and events in Activity.</small></div><Activity size={15}/></div>
        </aside>
      </div>
    </>
  );
}

function classify(d = '') {
  const s = d.toLowerCase();
  if (/dinner|lunch|restaurant|food|cafe|grocer/.test(s)) return 'Food & Dining';
  if (/movie|concert|game|music|netflix/.test(s)) return 'Entertainment';
  if (/flight|hotel|travel|cab|uber|train/.test(s)) return 'Travel';
  if (/electricity|water bill|internet|recharge|utility/.test(s)) return 'Utilities';
  if (/bill|rent|insurance|emi/.test(s)) return 'Bills';
  if (/shop|clothes|fashion|amazon|purchase/.test(s)) return 'Shopping';
  return 'Transfers';
}

function Transactions({ userId, items, onRefresh }) {
  const [selected, setSelected] = useState(null);
  const [events, setEvents] = useState([]);
  const [recovery, setRecovery] = useState(null);
  const [loading, setLoading] = useState(false);
  const [retrying, setRetrying] = useState(false);
  const [filter, setFilter] = useState('All');
  const [err, setErr] = useState('');

  const loadJourney = async transactionId => {
    try {
      return await api(`/transactions/${transactionId}/events`);
    } catch {
      return await api(`/payment-events/${transactionId}`);
    }
  };

  const open = async item => {
    setSelected(item);
    setEvents([]);
    setRecovery(null);
    setLoading(true);
    setErr('');
    try {
      const [timeline, decision] = await Promise.allSettled([
        loadJourney(item.transactionId),
        api(`/transactions/${item.transactionId}/recovery`),
      ]);
      if (timeline.status === 'rejected') throw timeline.reason;
      setEvents(timeline.value);
      if (decision.status === 'fulfilled') setRecovery(decision.value);
    } catch (e) {
      setErr(e.message);
    } finally {
      setLoading(false);
    }
  };

  const reconcileNow = async () => {
    if (!selected) return;
    setRetrying(true);
    setErr('');
    try {
      const updated = await api(`/payments/${selected.transactionId}/retry`, { method: 'POST' });
      const [timeline, decision] = await Promise.allSettled([
        loadJourney(selected.transactionId),
        api(`/transactions/${selected.transactionId}/recovery`),
      ]);
      setSelected(updated);
      if (timeline.status === 'fulfilled') setEvents(timeline.value);
      if (decision.status === 'fulfilled') setRecovery(decision.value);
      await onRefresh?.();
    } catch (e) {
      setErr(e.message);
    } finally {
      setRetrying(false);
    }
  };

  useEffect(() => {
    if (!selected || !PENDING_STATUSES.includes(selected.status)) return;
    let alive = true;
    const timer = setInterval(async () => {
      const [payment, timeline, decision] = await Promise.allSettled([
        api(`/payments/${selected.transactionId}`),
        loadJourney(selected.transactionId),
        api(`/transactions/${selected.transactionId}/recovery`),
      ]);
      if (!alive) return;
      if (payment.status === 'fulfilled') setSelected(payment.value);
      if (timeline.status === 'fulfilled') setEvents(timeline.value);
      if (decision.status === 'fulfilled') setRecovery(decision.value);
      onRefresh?.();
    }, 10000);
    return () => { alive = false; clearInterval(timer); };
  }, [selected?.transactionId, selected?.status, onRefresh]);

  const visible = items.filter(x =>
    filter === 'All' || (filter === 'Pending' ? PENDING_STATUSES.includes(x.status) : filter === 'Failed' ? ['FAILED', 'REVERSED'].includes(x.status) : x.status === filter.toUpperCase()));

  return (
    <>
      <PageTitle eyebrow="YOUR PAYMENT HISTORY" title="Transactions" subtitle="Every payment, received or sent, in one place." action={<button className="outline-button" onClick={onRefresh}>Refresh</button>}/>
      <section className="section-card">
        <div className="filter-row">
          {['All', 'Success', 'Pending', 'Failed'].map(x => (
            <button key={x} className={filter === x ? 'filter-active' : ''} onClick={() => setFilter(x)}>
              {x}{x === 'All' && <span>{items.length}</span>}
            </button>
          ))}
        </div>
        <TransactionRows items={visible} userId={userId} onSelect={open}/>
      </section>
      {selected && (
        <div className="modal-backdrop" onClick={() => setSelected(null)}>
          <div className="journey-modal" onClick={e => e.stopPropagation()}>
            <div className="modal-head"><div><div className="eyebrow muted">PAYMENT JOURNEY</div><h2>Transaction details</h2></div><button className="icon-button" onClick={() => setSelected(null)}><X size={18}/></button></div>
            <div className="detail-amount">{money(selected.amount)}<span className={`status-badge ${selected.status.toLowerCase()}`}>{selected.status}</span></div>
            <div className="detail-copy">{selected.description}<small>{date(selected.createdAt)} · {selected.category}</small><small>Reference: {selected.transactionId}</small></div>
            {recovery && recovery.action !== 'NONE' && (
              <div className={`recovery-card ${recovery.action.toLowerCase()}`}>
                <div className="eyebrow muted">PAYRESCUE · {recovery.action.replace('_', ' ')}</div>
                <b>{recovery.failureReason}</b>
                <p>{recovery.recommendation}</p>
                <small>{recovery.automated ? 'Automated demo recovery is active. Status refreshes automatically.' : 'Funds remain protected in HOLD pending review.'}</small>
                {PENDING_STATUSES.includes(selected.status) && (
                  <div style={{ marginTop: 10 }}>
                    <button type="button" className="outline-button" disabled={retrying} onClick={reconcileNow}>
                      {retrying ? 'Checking PayRescue…' : 'Check / Reconcile status'}
                    </button>
                  </div>
                )}
              </div>
            )}
            <div className="timeline">
              {loading ? <p>Loading payment journey…</p> : err ? <p className="form-error">{err}</p> : events.map((ev, i) => (
                <div className="timeline-item" key={i}>
                  <span className={`timeline-node ${i === events.length - 1 ? 'done' : ''}`}>{i === events.length - 1 ? <Check size={12}/> : <i/>}</span>
                  <div><b>{ev.stage}</b><p>{ev.note}</p><small>{date(ev.occurredAt)}</small></div>
                </div>
              ))}
            </div>
          </div>
        </div>
      )}
    </>
  );
}

function TransactionRows({ items = [], userId, onSelect, onEmpty }) {
  if (!items.length) return <div className="empty-state"><div className="empty-icon"><ArrowLeftRight size={21}/></div><h3>No transactions yet</h3><p>Your payments will show up here.</p>{onEmpty && <button className="outline-button" onClick={onEmpty}>Make your first transfer</button>}</div>;
  return (
    <div className="transaction-list">
      {items.map(item => {
        const received = userId && item.receiverId === userId && item.senderId !== userId;
        return (
          <button className="transaction-row" key={item.transactionId} onClick={() => onSelect?.(item)}>
            <span className={`tx-icon ${received ? 'received' : ''}`}>{received ? <ArrowDownLeft size={17}/> : <ArrowUpRight size={17}/>}</span>
            <span className="tx-main"><b>{received ? 'Money received' : item.description}</b><small>{date(item.createdAt)} <i>·</i> {item.category}</small></span>
            <span className="tx-amount"><b className={received ? 'incoming' : ''}>{received ? '+' : '−'}{money(item.amount)}</b><small><i className={`status-dot ${item.status.toLowerCase()}`}/>{item.status}</small></span>
            <ChevronRight className="tx-chevron" size={15}/>
          </button>
        );
      })}
    </div>
  );
}

function Insights({ user }) {
  const [period, setPeriod] = useState('month');
  const [data, setData] = useState(null);
  const [err, setErr] = useState('');
  const [usingFallback, setUsingFallback] = useState(false);
  const [limits, setLimits] = useState({ dailyLimit: '5000.00', monthlyLimit: '50000.00' });
  const [saving, setSaving] = useState(false);
  const [saved, setSaved] = useState(false);

  const load = useCallback(async () => {
    setErr(''); setSaved(false);
    try {
      const result = await api(`/insights/summary?period=${period}`);
      setData(result); setLimits({ dailyLimit: String(result.dailyLimit), monthlyLimit: String(result.monthlyLimit) }); setUsingFallback(false);
    } catch (primaryError) {
      try {
        const [all, configured] = await Promise.all([api('/insights/transactions'), api('/users/me/spending-limits')]);
        const now = new Date();
        const sameDay = d => d.toDateString() === now.toDateString();
        const sameMonth = d => d.getFullYear() === now.getFullYear() && d.getMonth() === now.getMonth();
        const outgoing = all.filter(p => p.senderId === user.id && p.status === 'SUCCESS' && p.category !== 'Wallet');
        const incoming = all.filter(p => p.receiverId === user.id && p.senderId !== user.id && p.status === 'SUCCESS' && p.category !== 'Wallet');
        const selected = outgoing.filter(p => { const d = new Date(p.createdAt); return period === 'day' ? sameDay(d) : period === 'year' ? d.getFullYear() === now.getFullYear() : sameMonth(d); });
        const categories = selected.reduce((sum, p) => ({ ...sum, [p.category]: (sum[p.category] || 0) + Number(p.amount) }), {});
        const total = rows => rows.reduce((sum, p) => sum + Number(p.amount), 0);
        const todaySpent = total(outgoing.filter(p => sameDay(new Date(p.createdAt))));
        const monthSpent = total(outgoing.filter(p => sameMonth(new Date(p.createdAt))));
        const todayReceived = total(incoming.filter(p => sameDay(new Date(p.createdAt))));
        const monthReceived = total(incoming.filter(p => sameMonth(new Date(p.createdAt))));
        const dailyLimit = Number(configured.dailyLimit), monthlyLimit = Number(configured.monthlyLimit);
        const top = Object.entries(categories).sort((a, b) => b[1] - a[1])[0]?.[0] || 'no category yet';
        const suggestion = todaySpent >= dailyLimit ? `You've used ${Math.round(todaySpent / dailyLimit * 100)}% of today's limit. Consider pausing non-essential spending today.` : monthSpent >= monthlyLimit ? `You've used ${Math.round(monthSpent / monthlyLimit * 100)}% of this month's limit. Review your remaining budget.` : `You're within your current spending limits. Most ${period === 'day' ? 'daily' : 'monthly'} spending went to ${top}.`;
        setData({ period, totalSpent: total(selected), categoryTotals: categories, suggestion, dailyLimit, monthlyLimit, todaySpent, monthSpent, todayReceived, monthReceived, dailyUsagePercent: dailyLimit ? todaySpent / dailyLimit * 100 : 0, monthlyUsagePercent: monthlyLimit ? monthSpent / monthlyLimit * 100 : 0, dailyBudgetStatus: todaySpent >= dailyLimit ? 'OVER_BUDGET' : todaySpent >= dailyLimit * .8 ? 'NEAR_LIMIT' : 'ON_TRACK', monthlyBudgetStatus: monthSpent >= monthlyLimit ? 'OVER_BUDGET' : monthSpent >= monthlyLimit * .8 ? 'NEAR_LIMIT' : 'ON_TRACK', dailyTrend: [], topCategory: top });
        setLimits({ dailyLimit: String(configured.dailyLimit), monthlyLimit: String(configured.monthlyLimit) }); setUsingFallback(true);
      } catch (error) { setErr(error.message || primaryError.message); setData(null); }
    }
  }, [period, user.id]);

  useEffect(() => { load(); }, [load]);

  const saveLimits = async e => {
    e.preventDefault(); setSaving(true); setErr(''); setSaved(false);
    try {
      await api('/users/me/spending-limits', { method: 'PUT', body: JSON.stringify({ dailyLimit: Number(limits.dailyLimit), monthlyLimit: Number(limits.monthlyLimit) }) });
      await load(); setSaved(true);
    } catch (error) { setErr(error.message); } finally { setSaving(false); }
  };

  const entries = Object.entries(data?.categoryTotals || {}).sort((a, b) => b[1] - a[1]);
  const max = Math.max(1, ...entries.map(x => Number(x[1])));
  const progress = (amount, limit) => limit > 0 ? Math.min(100, Number(amount || 0) / Number(limit) * 100) : 0;
  const budgetTone = status => status === 'OVER_BUDGET' ? 'over' : status === 'NEAR_LIMIT' ? 'near' : 'on-track';
  const caps = { day: 'TODAY', month: 'THIS MONTH', year: 'THIS YEAR' };

  return (
    <>
      <PageTitle eyebrow="YOUR MONEY, WITH CONTEXT" title="Spending insights" subtitle="Set your limits, watch your spending, and get helpful guidance." action={<button className="outline-button" onClick={load}>Refresh analysis</button>}/>
      <section className="insight-banner"><div className="insight-spark"><Sparkles size={20}/></div><div><div className="eyebrow">YOUR PAYFLOW INSIGHT · {data?.insightSource === 'gemini-or-fallback' && !usingFallback ? 'AI' : 'SMART ANALYSIS'}</div><p>{data?.suggestion || (err ? 'Insights are temporarily unavailable.' : 'Gathering your spending insights…')}</p>{usingFallback && <small>Insights service unavailable; showing locally calculated totals and budget guidance.</small>}</div><span className="banner-orb"/></section>
      <div className="insight-metrics">
        <article className="metric-card"><div className="metric-top">SPENT TODAY <ArrowUpRight size={15}/></div><div className="metric-value">{money(data?.todaySpent)}</div><div className="metric-note"><i/> Daily budget tracking</div></article>
        <article className="metric-card"><div className="metric-top">SPENT THIS MONTH <ChartNoAxesCombined size={15}/></div><div className="metric-value">{money(data?.monthSpent)}</div><div className="metric-note"><i/> Outgoing successful transfers</div></article>
        <article className="metric-card"><div className="metric-top">RECEIVED TODAY <ArrowDownLeft size={15}/></div><div className="metric-value">{money(data?.todayReceived)}</div><div className="metric-note"><i/> Incoming transfers</div></article>
        <article className="metric-card"><div className="metric-top">RECEIVED THIS MONTH <WalletIcon size={15}/></div><div className="metric-value">{money(data?.monthReceived)}</div><div className="metric-note"><i/> Incoming transfers</div></article>
      </div>
      <div className="budget-grid">
        {[['DAILY LIMIT', data?.todaySpent, data?.dailyLimit, data?.dailyUsagePercent, data?.dailyBudgetStatus, 'Today'], ['MONTHLY LIMIT', data?.monthSpent, data?.monthlyLimit, data?.monthlyUsagePercent, data?.monthlyBudgetStatus, 'This month']].map(([label, spent, limit, percent, status, caption]) => (
          <article className={`budget-card ${budgetTone(status)}`} key={label}>
            <div className="budget-head"><div><div className="eyebrow muted">{label}</div><small>{caption} · spent vs limit</small></div><span className={`budget-badge ${budgetTone(status)}`}>{status === 'OVER_BUDGET' ? 'Over limit' : status === 'NEAR_LIMIT' ? 'Near limit' : 'On track'}</span></div>
            <div className="budget-numbers"><b>{money(spent)}</b><span>of {money(limit)}</span><strong>{Number(percent || 0).toFixed(0)}%</strong></div>
            <div className="budget-track"><i style={{ width: `${progress(spent, limit)}%` }}/></div>
            <small className="budget-remaining">{Number(spent || 0) >= Number(limit || 0) ? `${money(Number(spent || 0) - Number(limit || 0))} above your limit` : `${money(Number(limit || 0) - Number(spent || 0))} remaining`}</small>
          </article>
        ))}
      </div>
      <div className="insight-layout">
        <section className="section-card spend-breakdown">
          <div className="section-head"><div><div className="eyebrow muted">WHERE IT GOES</div><h2>Spending by category</h2></div><div className="period-switch">{['day', 'month', 'year'].map(p => <button key={p} className={period === p ? 'selected' : ''} onClick={() => setPeriod(p)}>{p === 'day' ? 'Day' : p === 'month' ? 'Month' : 'Year'}</button>)}</div></div>
          <div className="spend-total"><span>{caps[period]}</span><b>{money(data?.totalSpent)}</b></div>
          {err ? <div className="form-error">{err}</div> : entries.length ? <div className="category-bars">{entries.map(([name, value], i) => <div className="bar-row" key={name}><div className="bar-label"><span><i className={`category-dot c${i % 5}`}/>{name}</span><b>{money(value)}</b></div><div className="bar-track"><i className={`bar-fill c${i % 5}`} style={{ width: `${Math.max(3, Number(value) / max * 100)}%` }}/></div></div>)}</div> : <div className="empty-state compact-empty"><div className="empty-icon"><ChartNoAxesCombined size={20}/></div><h3>No spending in this period</h3><p>Send money with a description to see your categories.</p></div>}
          {data?.dailyTrend?.length > 0 && <div className="trend-panel"><div className="eyebrow muted">LAST 7 DAYS</div><div className="trend-bars">{data.dailyTrend.map(day => <div className="trend-day" key={day.date} title={`${day.date}: ${money(day.amount)}`}><span style={{ height: `${Math.max(3, Number(day.amount) / Math.max(1, ...data.dailyTrend.map(d => Number(d.amount))) * 100)}%` }}/><small>{new Intl.DateTimeFormat('en-IN', { weekday: 'short' }).format(new Date(`${day.date}T12:00:00`))}</small></div>)}</div></div>}
        </section>
        <aside className="insight-side">
          <section className="section-card limits-editor"><div className="tip-icon"><ShieldCheck size={17}/></div><div className="eyebrow muted">YOUR SPENDING PLAN</div><h3>Set your limits</h3><p>Choose daily and monthly spending targets. PayFlow tracks successful outgoing transfers and excludes wallet top-ups.</p><form className="limits-form" onSubmit={saveLimits}><label>Daily limit (INR)<input type="number" min="1" step="0.01" required value={limits.dailyLimit} onChange={e => setLimits({ ...limits, dailyLimit: e.target.value })}/></label><label>Monthly limit (INR)<input type="number" min="1" step="0.01" required value={limits.monthlyLimit} onChange={e => setLimits({ ...limits, monthlyLimit: e.target.value })}/></label>{err && <div className="form-error">{err}</div>}{saved && <div className="saved-note"><Check size={14}/> Spending limits saved</div>}<button className="primary-button full" disabled={saving}>{saving ? 'Saving…' : 'Save spending limits'}<ChevronRight size={15}/></button></form></section>
          <div className="insight-footnote"><ShieldCheck size={15}/> Suggestions use transaction totals, not payment descriptions.</div>
        </aside>
      </div>
    </>
  );
}

function Notifications({ items, onRead, onReadAll }) {
  const unread = items.filter(n => !n.read).length;
  return (
    <>
      <PageTitle eyebrow="UP TO DATE, AT A GLANCE" title="Notifications" subtitle="A record of money moving in and out of your wallet." action={unread > 0 && <button className="outline-button" onClick={onReadAll}>Mark all as read</button>}/>
      <section className="section-card">
        <div className="section-head"><div><div className="eyebrow muted">INBOX</div><h2>Recent updates</h2></div><span className="notification-count">{unread} unread · {items.length} updates</span></div>
        {items.length ? <div className="transaction-list">{items.map(n => <button className={`notification-row ${n.read ? 'read' : ''}`} key={n.id} onClick={() => !n.read && onRead(n.id)}><span className="notification-icon"><Bell size={16}/></span><div><b>{n.message}</b><small>{date(n.createdAt)}</small></div><span className="notification-ref">{n.transactionId.slice(0, 8)}…</span>{!n.read && <span className="notification-ref">UNREAD</span>}</button>)}</div> : <div className="empty-state"><div className="empty-icon"><Bell size={20}/></div><h3>You're all caught up</h3><p>Payment updates will appear here.</p></div>}
      </section>
    </>
  );
}

function Profile({ user, onUpdate }) {
  const [profile, setProfile] = useState(user);
  const [name, setName] = useState(user.name || '');
  const [busy, setBusy] = useState(false);
  const [err, setErr] = useState('');

  useEffect(() => {
    api('/users/me').then(me => { setProfile(me); setName(me.name || ''); }).catch(() => {});
  }, []);

  const save = async e => {
    e.preventDefault();
    setBusy(true); setErr('');
    try {
      const updated = await api('/users/me', { method: 'PUT', body: JSON.stringify({ name }) });
      setProfile(updated);
      onUpdate(updated);
    } catch (x) {
      setErr(x.message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <>
      <PageTitle eyebrow="ACCOUNT SETTINGS" title="User profile" subtitle="Manage your PayFlow identity and inspect account details."/>
      <div className="wallet-layout">
        <section className="section-card">
          <div className="section-head"><div><div className="eyebrow muted">IDENTITY</div><h2>Account details</h2></div></div>
          <div className="detail-copy">
            <small>User ID: {profile.id}</small>
            <small>Email: {profile.email}</small>
            <small>Phone: {profile.phoneNumber || 'Not set'}</small>
            <small>Role: {profile.role} · KYC: {profile.kycStatus || 'PENDING'}</small>
          </div>
        </section>
        <section className="section-card">
          <div className="section-head"><div><div className="eyebrow muted">UPDATE PROFILE</div><h2>Display name</h2></div></div>
          <form className="form-stack" onSubmit={save}>
            <label>Full name<input required maxLength={120} value={name} onChange={e => setName(e.target.value)}/></label>
            {err && <div className="form-error">{err}</div>}
            <button className="primary-button full" disabled={busy}>{busy ? 'Saving…' : 'Save changes'}<ChevronRight size={16}/></button>
          </form>
        </section>
      </div>
    </>
  );
}

function Admin() {
  const [users, setUsers] = useState([]);
  const [payments, setPayments] = useState([]);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [report, setReport] = useState(null);
  const [checking, setChecking] = useState(false);

  const load = useCallback(async () => {
    try {
      const [u, p] = await Promise.all([api('/admin/users'), api('/admin/payments')]);
      setUsers(u); setPayments(p); setError('');
    } catch (e) { setError(e.message); }
  }, []);

  const reconcile = useCallback(async () => {
    setChecking(true);
    try { setReport(await api('/admin/reconciliation')); setError(''); }
    catch (e) { setError(e.message); }
    finally { setChecking(false); }
  }, []);

  useEffect(() => { load(); reconcile(); }, [load, reconcile]);

  const setRole = async (user, role) => {
    setBusy(true);
    try { await api(`/admin/users/${user.id}/role?role=${role}`, { method: 'PUT' }); await load(); }
    catch (e) { setError(e.message); }
    finally { setBusy(false); }
  };

  return (
    <>
      <PageTitle eyebrow="ADMINISTRATION" title="PayFlow overview" subtitle="Manage account roles and review recent payment activity." action={<button className="outline-button" onClick={() => { load(); reconcile(); }}>Refresh</button>}/>
      {error && <div className="form-error">{error}</div>}
      <div className="metric-row">
        <Metric icon={Activity} label="USERS" value={users.length} note="Registered accounts"/>
        <Metric icon={ArrowLeftRight} label="PAYMENTS" value={payments.length} note="Recent records"/>
        <Metric icon={Check} label="SUCCESSFUL" value={payments.filter(p => p.status === 'SUCCESS').length} note="Completed"/>
        <Metric icon={X} label="FAILED" value={payments.filter(p => p.status === 'FAILED').length} note="Review"/>
      </div>
      <section className="section-card reconciliation-panel">
        <div className="section-head"><div><div className="eyebrow muted">LEDGER CHECK</div><h2>Payment & wallet reconciliation</h2></div><button className="outline-button" disabled={checking} onClick={reconcile}>{checking ? 'Checking…' : 'Run reconciliation'}</button></div>
        {report ? (
          <>
            <div className="reconciliation-summary"><b>{report.issueCount === 0 ? 'All records match' : `${report.issueCount} item${report.issueCount === 1 ? '' : 's'} need review`}</b><span>{report.paymentsChecked} payments · {report.walletsChecked} wallets checked</span><small>Checked {date(report.checkedAt)}</small></div>
            {report.issues.length ? <div className="reconciliation-issues">{report.issues.map((issue, i) => <div className="reconciliation-issue" key={`${issue.code}-${issue.transactionId || i}`}><span>{issue.code.replaceAll('_', ' ')}</span><p>{issue.detail}</p>{issue.transactionId && <small>Transaction {issue.transactionId}</small>}</div>)}</div> : <div className="empty-state compact-empty"><div className="empty-icon"><ShieldCheck size={20}/></div><h3>No mismatches found</h3><p>Payment records, journey events, outbox and wallet ledger balances agree.</p></div>}
          </>
        ) : <div className="empty-state compact-empty"><h3>{checking ? 'Checking payment and wallet records…' : 'Run a check to compare your ledger.'}</h3></div>}
      </section>
      <section className="section-card" style={{ marginTop: 16 }}>
        <div className="section-head"><div><div className="eyebrow muted">USER ACCESS</div><h2>Accounts</h2></div></div>
        {users.map(u => <div className="notification-row read" key={u.id}><span className="avatar small">{initials(u.name)}</span><div><b>{u.name}</b><small>{u.email} · {u.role}</small></div><button className="outline-button" disabled={busy} onClick={() => setRole(u, u.role === 'ADMIN' ? 'USER' : 'ADMIN')}>{u.role === 'ADMIN' ? 'Make user' : 'Make admin'}</button></div>)}
      </section>
      <section className="section-card" style={{ marginTop: 16 }}>
        <div className="section-head"><div><div className="eyebrow muted">PAYMENT MONITOR</div><h2>Recent payments</h2></div></div>
        <TransactionRows items={payments} onSelect={() => {}}/>
      </section>
    </>
  );
}

function PageTitle({ eyebrow, title, subtitle, action }) {
  return <div className="page-title"><div><div className="eyebrow muted">{eyebrow}</div><h1>{title}</h1><p>{subtitle}</p></div>{action}</div>;
}
