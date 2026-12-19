const API = import.meta.env.VITE_API_URL || '/api';

function resolveEndpoint(path) {
  const payment = import.meta.env.VITE_PAYMENT_API_URL || '/payment-api';
  const transactions = import.meta.env.VITE_TRANSACTION_API_URL || '/transaction-api';
  if (/^\/payments\/user\/\d+(?:\?|$)/.test(path)) return `${transactions}/api/transactions`;
  if (/^\/payments\/[^/?]+\/(retry|reconciliation)(?:\?|$)/.test(path)) return `${payment}/api${path}`;
  if (/^\/payment-events\/[^/?]+(?:\?|$)/.test(path)) {
    const id = path.replace(/^\/payment-events\//, '').split('?')[0];
    return `${payment}/api/transactions/${id}/events`;
  }
  const paymentDetail = path.match(/^\/payments\/([^/?]+)(\?.*)?$/);
  if (paymentDetail) return `${transactions}/api/transactions/${paymentDetail[1]}${paymentDetail[2] || ''}`;
  const journey = path.match(/^\/transactions\/([^/?]+)\/events(\?.*)?$/);
  if (journey) return `${transactions}/api/transactions/${journey[1]}/journey${journey[2] || ''}`;
  if (/^\/transactions\/[^/?]+\/recovery(?:\?|$)/.test(path)) return `${payment}/api${path}`;
  if (/^\/(payments|wallet|dashboard|admin\/payments|admin\/reconciliation)(?:\/|\?|$)/.test(path)) return `${payment}/api${path}`;
  return `${API}${path}`;
}

export async function api(path, options = {}) {
  const token = localStorage.getItem('payflow-token') || sessionStorage.getItem('payflow-token');
  const endpoint = resolveEndpoint(path);
  let response;
  try {
    response = await fetch(endpoint, {
      ...options,
      headers: {
        'Content-Type': 'application/json',
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...options.headers,
      },
    });
  } catch {
    throw new Error('Cannot reach PayFlow. Check the API (8087), notification (8081), insights (8082), user (8083), wallet (8084), transaction (8085), and payment (8086) services.');
  }

  const data = await response.json().catch(() => ({}));
  if (response.status === 401 && !/^\/(auth\/login|auth\/register)(\?|$)/.test(path)) {
    window.dispatchEvent(new Event('payflow:session-expired'));
  }
  if (response.status === 502 || response.status === 503) {
    if (endpoint.includes('/payment-api/')) {
      throw new Error('Payment Service is unreachable. Start Payment Service (8086), Wallet Service (8084), MySQL, and Kafka, then retry. If this was a transfer or wallet action, retry the same request so its idempotency key is reused.');
    }
    if (endpoint.includes('/transaction-api/')) {
      throw new Error('Transaction Service is unreachable. Start Transaction Service (8085) and Kafka, then refresh.');
    }
    throw new Error('A PayFlow service is unavailable. Check that the required service is running, then retry.');
  }
  if (!response.ok) throw new Error(data.message || data.error || `Request failed (${response.status})`);
  return data;
}
