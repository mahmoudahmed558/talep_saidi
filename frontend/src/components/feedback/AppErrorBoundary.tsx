import React from 'react'
import { ServerErrorPage } from './SaidiErrorScreens'

interface ErrorBoundaryState {
  hasError: boolean
}

export class AppErrorBoundary extends React.Component<
  { children: React.ReactNode },
  ErrorBoundaryState
> {
  state: ErrorBoundaryState = { hasError: false }

  static getDerivedStateFromError(): ErrorBoundaryState {
    return { hasError: true }
  }

  render() {
    if (this.state.hasError) {
      return (
        <div className="min-h-dvh grid place-items-center bg-[var(--color-bg)]">
          <ServerErrorPage onReset={() => this.setState({ hasError: false })} />
        </div>
      )
    }
    return this.props.children
  }
}
