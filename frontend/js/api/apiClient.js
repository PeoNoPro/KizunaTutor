/**
 * KizunaTutor - Decoupled REST API Client (Zero-Reload)
 * Compliant with Graphify Architecture & Impeccable standards
 */

const USE_SAME_ORIGIN_PROXY = typeof window !== 'undefined'
  && window.location.protocol !== 'file:'
  && !['5500', '5501'].includes(window.location.port);

const API_BASE_URL = USE_SAME_ORIGIN_PROXY
  ? '/api'
  : 'http://localhost:8085/api';

const AGENT_MEMORY_URL = USE_SAME_ORIGIN_PROXY
  ? '/memory'
  : 'http://localhost:8085/memory';

class ApiClient {
  constructor() {
    this.baseUrl = API_BASE_URL;
    this.memoryUrl = AGENT_MEMORY_URL;
  }

  getAuthHeaders() {
    const headers = {
      'Content-Type': 'application/json',
      'Accept': 'application/json'
    };
    try {
      const token = localStorage.getItem('kizuna_token') || localStorage.getItem('access_token') || localStorage.getItem('token');
      if (token) {
        headers['Authorization'] = `Bearer ${token}`;
      }
    } catch (e) {}
    return headers;
  }

  async request(endpoint, options = {}) {
    const cleanEndpoint = (!endpoint.startsWith('http') && this.baseUrl.endsWith('/api') && endpoint.startsWith('/api/'))
      ? endpoint.slice(4)
      : endpoint;
    const url = cleanEndpoint.startsWith('http') ? cleanEndpoint : `${this.baseUrl}${cleanEndpoint.startsWith('/') ? '' : '/'}${cleanEndpoint}`;
    const config = {
      ...options,
      headers: {
        ...this.getAuthHeaders(),
        ...(options.headers || {})
      }
    };

    try {
      const response = await fetch(url, config);
      const contentType = response.headers.get('content-type') || '';
      
      let resData = null;
      if (contentType.includes('application/json')) {
        resData = await response.json();
      } else {
        const text = await response.text();
        try {
          resData = JSON.parse(text);
        } catch {
          resData = text;
        }
      }

      if (response.status === 401 && resData && resData.code === 'ACCOUNT_BLOCKED') {
        handleBlockedAccountResponse(response.status, resData);
        const err = new Error(resData.message || 'Tài khoản của bạn hiện đang bị tạm khóa/cấm.');
        err.status = 401;
        err.code = 'ACCOUNT_BLOCKED';
        throw err;
      }

      if (!response.ok) {
        const message = (resData && (resData.message || resData.error)) || `Lỗi máy chủ: HTTP ${response.status}`;
        const err = new Error(message);
        err.status = response.status;
        throw err;
      }

      // Chuẩn hóa cấu trúc gói tin thống nhất { status, success, message, data }
      if (resData && typeof resData === 'object' && ('success' in resData || 'data' in resData)) {
        return {
          status: resData.status || response.status,
          success: resData.success !== false,
          message: resData.message || 'Thao tác thành công',
          data: resData.data !== undefined ? resData.data : resData
        };
      }

      return {
        status: response.status,
        success: true,
        message: 'Thao tác thành công',
        data: resData
      };
    } catch (err) {
      console.warn(`[ApiClient] Request to ${endpoint} failed:`, err);
      return {
        status: err.status || 500,
        success: false,
        message: err.message || 'Không thể kết nối đến máy chủ',
        data: null,
        error: err
      };
    }
  }

  get(endpoint, params = {}) {
    const query = new URLSearchParams();
    Object.entries(params).forEach(([k, v]) => {
      if (v !== undefined && v !== null && v !== '') {
        query.append(k, v);
      }
    });
    const queryString = query.toString();
    const fullUrl = queryString ? `${endpoint}${endpoint.includes('?') ? '&' : '?'}${queryString}` : endpoint;
    return this.request(fullUrl, { method: 'GET' });
  }

  post(endpoint, data = {}) {
    return this.request(endpoint, {
      method: 'POST',
      body: JSON.stringify(data)
    });
  }

  put(endpoint, data = {}) {
    return this.request(endpoint, {
      method: 'PUT',
      body: JSON.stringify(data)
    });
  }

  delete(endpoint) {
    return this.request(endpoint, { method: 'DELETE' });
  }

  // =========================================================================
  // KANJI & VOCABULARY APIS
  // =========================================================================
  kanji = {
    search: (params) => this.get('/learner/kanji/search', params),
    detail: (char) => this.get('/learner/kanji/detail', { char }),
    getById: (id) => this.get('/learner/kanji/detail', { id }),
    getByChar: (char) => this.get(`/kanji/${encodeURIComponent(char)}`)
  };

  // =========================================================================
  // AI WRITING & GRAMMAR
  // =========================================================================
  aiWriting = {
    check: (payload) => this.post('/learner/ai-writing/check', payload)
  };

  // =========================================================================
  // AGENT MEMORY (BACKEND 8085 / PROXY)
  // =========================================================================
  memory = {
    /**
     * Gửi ngữ cảnh học tập / nét vẽ / lỗi sai vào bộ nhớ dài hạn Sensei AI
     */
    append: async (memoryItem = {}) => {
      const legacyMeta = memoryItem.metadata || {};
      const payload = {
        timestamp: new Date().toISOString(),
        feature: memoryItem.feature || 'shodo',
        targetChar: memoryItem.targetChar ?? legacyMeta.targetChar ?? null,
        score: typeof memoryItem.score === 'number'
          ? memoryItem.score
          : (typeof legacyMeta.score === 'number' ? legacyMeta.score : 0),
        feedback: memoryItem.feedback || memoryItem.content || '',
        context: memoryItem.context || {
          ...legacyMeta,
          ...(memoryItem.sessionId ? { sessionId: memoryItem.sessionId } : {}),
          ...(memoryItem.jlptLevel ? { jlptLevel: memoryItem.jlptLevel } : {}),
          ...(memoryItem.mistakes ? { mistakes: memoryItem.mistakes } : {})
        }
      };

      try {
        const res = await fetch(`${AGENT_MEMORY_URL}/append`, {
          method: 'POST',
          headers: this.getAuthHeaders(),
          credentials: 'include',
          body: JSON.stringify(payload),
          signal: AbortSignal.timeout(5000)
        });
        if (res.ok) {
          return await res.json();
        }
      } catch (e) {
        console.debug('[AgentMemory] Backend memory endpoint offline, storing in local fallback:', e);
      }

      // Fallback lưu cục bộ để không bao giờ đánh mất lịch sử
      try {
        const key = `kizuna_memory_${payload.feature}`;
        const existing = JSON.parse(localStorage.getItem(key) || '[]');
        existing.unshift(payload);
        if (existing.length > 50) existing.pop();
        localStorage.setItem(key, JSON.stringify(existing));
      } catch (e) {}

      return {
        status: 200,
        success: true,
        message: 'Đã ghi nhận vào bộ nhớ Sensei AI (Local Cache)',
        data: payload
      };
    },

    /**
     * Lấy ngữ cảnh gợi ý từ bộ nhớ gần nhất để đưa ra nhận xét cá nhân hóa
     */
    getRecentAdvice: (feature = 'shodo') => {
      try {
        const key = `kizuna_memory_${feature}`;
        const history = JSON.parse(localStorage.getItem(key) || '[]');
        return history.slice(0, 5);
      } catch (e) {
        return [];
      }
    }
  };
}

export function handleBlockedAccountResponse(status, resData, env = {}) {
  if (status !== 401 || !resData || resData.code !== 'ACCOUNT_BLOCKED') {
    return false;
  }
  const storage = env.storage ?? (typeof localStorage !== 'undefined' ? localStorage : null);
  const doc = env.document ?? (typeof document !== 'undefined' ? document : null);
  const win = env.window ?? (typeof window !== 'undefined' ? window : null);

  if (storage) {
    ['kizuna_token', 'kizuna_user', 'access_token', 'refresh_token', 'token'].forEach((k) => {
      try { storage.removeItem(k); } catch (e) {}
    });
  }
  if (doc) {
    try { doc.cookie = 'access_token=; Max-Age=0; path=/'; } catch (e) {}
  }
  if (win && win.location && !String(win.location.pathname || '').startsWith('/login')) {
    win.location.href = '/login?error=account_blocked';
  }
  return true;
}

export const apiClient = new ApiClient();
export default apiClient;

// Gắn toàn cục cho phép sử dụng thuận tiện ở mọi script
if (typeof window !== 'undefined') {
  window.apiClient = apiClient;
  window.API_CLIENT = apiClient;
}
