import { Body, Controller, Get, HttpCode, HttpStatus, Post } from '@nestjs/common';
import { ApiExcludeController } from '@nestjs/swagger';
import { Authenticated } from 'src/middleware/auth.guard.js';
import { ForkUpdaterService, type ForkUpdateStatusDto } from 'src/services/fork-updater.service.js';

@ApiExcludeController()
@Controller('fork-updater')
export class ForkUpdaterController {
  constructor(private service: ForkUpdaterService) {}

  @Get('status')
  @Authenticated({ admin: true })
  getStatus(): Promise<ForkUpdateStatusDto> {
    return this.service.getStatus();
  }

  @Post('apply')
  @Authenticated({ admin: true })
  @HttpCode(HttpStatus.ACCEPTED)
  applyUpdate(@Body() body?: { tag?: string }): Promise<{ started: boolean; targetVersion: string }> {
    return this.service.triggerUpdate(body?.tag);
  }
}
