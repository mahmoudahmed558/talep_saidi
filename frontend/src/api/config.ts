export const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL as string | undefined)?.replace(/\/$/, '') ?? ''
export const API_MODE = ((import.meta.env.VITE_API_MODE as string | undefined) ?? 'live').toLowerCase()
export const IS_MOCK = API_MODE === 'mock'

/** Single official source of truth for all contact details shown anywhere in the app (ISS-02). */
export const SUPPORT_CONTACT = {
  phone: '01146928851',
  phoneHref: 'tel:01146928851',
  whatsappUrl: 'https://wa.me/201146928851',
  email: 'mahmoudaahmedo404@gmail.com',
  emailHref: 'mailto:mahmoudaahmedo404@gmail.com',
} as const
