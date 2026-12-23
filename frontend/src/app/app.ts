import { Component, ElementRef, viewChild } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { ErrorBanner } from './core/layout/error-banner';
import { Header } from './core/layout/header';

@Component({
  imports: [RouterOutlet, Header, ErrorBanner],
  selector: 'app-root',
  templateUrl: './app.html',
})
export class App {
  private readonly main = viewChild.required<ElementRef<HTMLElement>>('main');

  /** Not a plain `#main` link: with `<base href="/">` it would leave the current page. */
  protected skipToMain(event: Event): void {
    event.preventDefault();
    this.main().nativeElement.focus();
  }
}
