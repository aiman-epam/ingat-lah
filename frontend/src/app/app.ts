import { Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { ErrorBanner } from './core/layout/error-banner';
import { Header } from './core/layout/header';

@Component({
  imports: [RouterOutlet, Header, ErrorBanner],
  selector: 'app-root',
  templateUrl: './app.html',
})
export class App {}
