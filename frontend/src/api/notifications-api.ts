import { http } from './http'
import {
  normalizePage,
  toBackendPageParams,
  type BackendPageResponse,
  type NormalizedPage,
} from './types'

export interface NotificationItemDto {
  id: number
  userId: string
  type: string
  title: string
  body: string
  payload: Record<string, unknown> | null
  read: boolean
  readAt: string | null
  createdAt: string
}

export interface UnreadNotificationCountDto {
  unreadCount: number
}

export interface MarkAllReadResponseDto {
  markedCount: number
}

export interface NotificationListParams {
  unreadOnly?: boolean
  uiPage?: number
  size?: number
}

export const notificationsApi = {
  async list(params: NotificationListParams = {}): Promise<NormalizedPage<NotificationItemDto>> {
    const { page, size } = toBackendPageParams(params.uiPage ?? 1, params.size ?? 15)
    const raw = await http.get<BackendPageResponse<NotificationItemDto>>('/notifications', {
      unreadOnly: params.unreadOnly ? true : undefined,
      page,
      size,
    })
    return normalizePage(raw, params.uiPage ?? 1, size)
  },

  getUnreadCount() {
    return http.get<UnreadNotificationCountDto>('/notifications/unread-count')
  },

  markAsRead(notificationId: number) {
    return http.patch<NotificationItemDto>(`/notifications/${notificationId}/read`, {})
  },

  markAllAsRead() {
    return http.post<MarkAllReadResponseDto>('/notifications/read-all', {})
  },
}
