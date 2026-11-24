export const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL as string | undefined)?.replace(/\/$/, '') ?? ''
export const API_MODE = ((import.meta.env.VITE_API_MODE as string | undefined) ?? 'live').toLowerCase()
export const IS_MOCK = API_MODE === 'mock'

export const SUPPORT_CONTACT = {
  phone: (import.meta.env.VITE_SUPPORT_PHONE as string | undefined) ?? '+20 123 456 7890',
  email: (import.meta.env.VITE_SUPPORT_EMAIL as string | undefined) ?? 'info@saidi-student.com',
} as const
